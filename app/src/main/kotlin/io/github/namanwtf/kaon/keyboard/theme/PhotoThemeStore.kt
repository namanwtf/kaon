package io.github.namanwtf.kaon.keyboard.theme

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Where a [BackdropDrawable] gets the photo from: at once when it is ready, else later through [load] (never on its thread). */
interface PhotoSource {
    /** The decoded, softened picture for [b] if it is ready (not dimmed: the drawable dims it as it draws). */
    fun cached(b: Backdrop.Photo): Bitmap?

    /**
     * Prepares [b]'s picture off the main thread and calls [done] on the main thread with it (null when there is none). When the
     * picture was dropped while it was being prepared (the keyboard was hidden, memory is short), nothing is handed over:
     * [dropped] is called instead (on the main thread), and the caller asks again when it is next drawn.
     */
    fun load(b: Backdrop.Photo, dropped: () -> Unit = {}, done: (Bitmap?) -> Unit)

    /** Tells [user] (held weakly) when the decoded picture is dropped, so it lets go of its own reference too. */
    fun watch(user: PhotoUser) = Unit
}

/** Something that draws a picture from a [PhotoSource] and must let go of it when the source drops it. */
interface PhotoUser {
    /** The source dropped its picture (memory is short, the keyboard is hidden, or the photo is gone): drop yours. Main thread. */
    fun photoDropped()
}

/**
 * The user's own photo for the keyboard's background, kept private: it is chosen with the system photo picker (no storage
 * permission), processed once ([PhotoProcessing]) and a small copy is written to the app's no-backup files
 * (`noBackupFilesDir/theme/photo.jpg`, with its average colour in `photo.txt`), which no backup or device transfer copies
 * (the app also has `allowBackup="false"`). Nothing else is kept: not the original, not its name or place. It never leaves
 * the phone. [remove] deletes it; leaving the gallery with another theme chosen does that too (see ThemeChoice).
 *
 * The keyboard draws it from one decoded picture per blur level, prepared on a background thread ([load]) and dropped when
 * the keyboard is hidden or the system asks for memory; the dim is applied as it is drawn, so moving the Dim slider decodes
 * nothing.
 */
object PhotoThemeStore : PhotoSource {
    private const val DIR = "theme"
    private const val NAME = "photo.jpg"
    private const val META = "photo.txt"
    private const val JPEG_QUALITY = 88

    /** The average colour of a photo whose own could not be read: a mid grey (the theme's colours read over any photo). */
    const val UNKNOWN_AVERAGE = Backdrop.Photo.DEFAULT_AVERAGE

    sealed interface Result {
        data class Saved(val width: Int, val height: Int) : Result
        data object Unreadable : Result
        data object TooSmall : Result
        data object TooLarge : Result
    }

    fun file(context: Context): File = File(File(io.github.namanwtf.kaon.directboot.AppStorage.noBackupFilesDir(context), DIR), NAME)

    fun exists(context: Context): Boolean = file(context).isFile

    private fun meta(photo: File) = File(photo.parentFile, META)

    /** The backdrop of the stored photo with the user's dim and blur, or null when there is none. */
    fun backdrop(context: Context, dimPercent: Int, blur: PhotoBlur): Backdrop.Photo? {
        // the photo is in credential-encrypted storage: before the first unlock after a restart there is none (the keyboard on
        // the lock screen has its default look then, see docs/PRIVACY.md)
        if (!io.github.namanwtf.kaon.directboot.AppStorage.isUnlocked(context)) return null
        val f = file(context)
        if (!f.isFile) return null
        watchMemory(context)
        val stamp = f.lastModified() * 31 + f.length()
        return Backdrop.Photo(f.absolutePath, stamp, dimPercent.coerceIn(PhotoLimits.MIN_DIM, PhotoLimits.MAX_DIM), blur, averageOf(f, stamp))
    }

    private var average: kotlin.Pair<Long, Int>? = null

    /** A photo whose average is being worked out in the background (its stamp), so it is asked for once. */
    private var averaging: Long? = null

    /**
     * The stored photo's average colour, read once per photo from `photo.txt`. Never decodes the photo on the calling thread
     * (the theme is resolved on the main thread): if `photo.txt` is missing, the average is worked out on the background
     * thread ([executor]) and written there, and [UNKNOWN_AVERAGE] (a mid grey, which the theme's colours read over) is used
     * until the theme is resolved again.
     */
    private fun averageOf(f: File, stamp: Long): Int {
        synchronized(this) { average?.let { if (it.first == stamp) return it.second } }
        val read = try {
            meta(f).takeIf { it.isFile }?.readText()?.trim()?.removePrefix("average=#")?.toLong(16)?.toInt()?.or(0xFF shl 24)
        } catch (_: Exception) {
            null
        }
        if (read != null) {
            synchronized(this) { average = stamp to read }
            return read
        }
        val start = synchronized(this) {
            if (averaging == stamp) false else true.also { averaging = stamp }
        }
        if (start) {
            executor.execute {
                val avg = try {
                    BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = 16 })?.let { bmp ->
                        val px = IntArray(bmp.width * bmp.height)
                        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                        bmp.recycle()
                        PhotoProcessing.average(px)
                    }
                } catch (_: Throwable) {
                    null
                }
                synchronized(this) {
                    if (averaging == stamp) averaging = null
                    // the photo may have been replaced or removed meanwhile: only the same photo gets this average
                    if (avg != null && f.isFile && f.lastModified() * 31 + f.length() == stamp) {
                        writeMeta(f, avg)
                        average = stamp to avg
                    }
                }
            }
        }
        return UNKNOWN_AVERAGE
    }

    private fun writeMeta(photo: File, avg: Int) {
        val m = meta(photo)
        val tmp = File(m.parentFile, "$META.tmp")
        try {
            tmp.writeText("average=#%06X\n".format(avg and 0xFFFFFF))
            if (!tmp.renameTo(m)) { m.delete(); tmp.renameTo(m) }
        } catch (_: IOException) {
        } finally {
            tmp.delete()
        }
    }

    /** Deletes the stored photo, what is known about it, and the pictures drawn from it. */
    fun remove(context: Context) {
        val f = file(context)
        f.delete()
        File(f.parentFile, "$NAME.tmp").delete()
        meta(f).delete()
        File(f.parentFile, "$META.tmp").delete()
        drop()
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
        val tmp = File(target.parentFile, "${target.name}.tmp")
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
            // the picture as it is seen (upright): what is cropped, and so what decides the sample size and the minimum
            val turnedSides = rotation == 90 || rotation == 270
            val uprightW = if (turnedSides) bounds.outHeight else bounds.outWidth
            val uprightH = if (turnedSides) bounds.outWidth else bounds.outHeight
            if (PhotoProcessing.checkCrop(uprightW, uprightH) != PhotoProcessing.Check.OK) return Result.TooSmall
            val opts = BitmapFactory.Options().apply { inSampleSize = PhotoProcessing.decodeSampleSize(uprightW, uprightH) }
            var bmp = limited(open()).use { BitmapFactory.decodeStream(it, null, opts) } ?: return Result.Unreadable
            if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                val turned = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (turned !== bmp) bmp.recycle()
                bmp = turned
            }
            val crop = PhotoProcessing.cropRect(bmp.width, bmp.height)
            if (crop[2] < PhotoProcessing.MIN_SIDE || crop[3] < PhotoProcessing.MIN_SIDE) {
                bmp.recycle()
                return Result.TooSmall
            }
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
            val avg = PhotoProcessing.average(px)
            val out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
            target.parentFile?.mkdirs()
            tmp.outputStream().use { if (!out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)) throw IOException("not written") }
            out.recycle()
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) throw IOException("not stored")
            }
            writeMeta(target, avg)
            drop()
            return Result.Saved(w, h)
        } catch (_: OutOfMemoryError) {
            return Result.TooLarge
        } catch (_: TooLong) {
            return Result.TooLarge
        } catch (_: Exception) {
            return Result.Unreadable
        } finally {
            // whatever happened, no half-written copy is left behind
            tmp.delete()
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

    private data class Key(val path: String, val stamp: Long, val blur: PhotoBlur)

    private fun keyOf(b: Backdrop.Photo) = Key(b.path, b.stamp, b.blur)

    /** The one decoded picture kept (for the blur in use); the dim is not in it. */
    private var base: kotlin.Pair<Key, Bitmap>? = null
    private var loading: Key? = null

    /** Who asked for a picture, and in which [generation]: a drop in between hands them nothing. */
    private class Waiter(val key: Key, val generation: Long, val done: (Bitmap?) -> Unit, val dropped: () -> Unit)
    private val waiting = ArrayList<Waiter>()

    /** Counts the drops: a decode that was under way when the picture was dropped or removed is not kept. */
    private var generation = 0L

    /** The drawables that hold the picture (weakly: a closed settings screen's preview goes away by itself). */
    private val users: MutableSet<PhotoUser> = java.util.Collections.newSetFromMap(java.util.WeakHashMap())

    override fun watch(user: PhotoUser) {
        synchronized(this) { users += user }
    }

    /** Runs the decoding: one background thread, started when needed and ended a few seconds after the last job. */
    internal var executor: Executor = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue())

    /** Delivers a finished picture: on the main thread. */
    internal var deliver: (Runnable) -> Unit = { Handler(Looper.getMainLooper()).post(it) }

    override fun cached(b: Backdrop.Photo): Bitmap? = synchronized(this) { base?.takeIf { it.first == keyOf(b) }?.second }

    override fun load(b: Backdrop.Photo, dropped: () -> Unit, done: (Bitmap?) -> Unit) {
        val key = keyOf(b)
        val gen: Long
        synchronized(this) {
            base?.let { if (it.first == key) { val bmp = it.second; deliver { done(bmp) }; return } }
            waiting += Waiter(key, generation, done, dropped)
            if (loading == key) return
            loading = key
            gen = generation
        }
        executor.execute {
            val bmp = decode(b)
            val mine: List<Waiter>
            val current: Boolean
            synchronized(this) {
                current = generation == gen
                // dropped or removed meanwhile: not kept, and not handed to anyone (a hidden keyboard holds no picture)
                if (bmp != null && current) base = key to bmp
                if (loading == key && current) loading = null
                mine = waiting.filter { it.key == key && it.generation == gen }
                waiting.removeAll { it.key == key && it.generation == gen }
            }
            if (current) deliver { for (w in mine) w.done(bmp) }
            else deliver { for (w in mine) w.dropped() }
        }
    }

    /**
     * Reads the stored photo for [b]'s blur: a stronger blur decodes a smaller picture and softens it once more (drawn scaled
     * up with filtering). Null when the file is gone or unreadable. Slow (10 to 20 ms): never on the main thread but in tests.
     */
    internal fun decode(b: Backdrop.Photo): Bitmap? {
        val f = File(b.path)
        if (!f.isFile) return null
        val down = PhotoProcessing.blurDownscale(b.blur)
        val src = try {
            BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = down })
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null
        if (down == 1) return src
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        src.recycle()
        PhotoProcessing.boxBlur(px, w, h, 2, passes = 2)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Forgets the decoded picture, and has every drawable that holds it let go too (they ask again when next drawn). */
    internal fun drop() {
        val holders: List<PhotoUser>
        synchronized(this) {
            base = null
            loading = null
            generation++
            // walked with the iterator: an entry the collector clears meanwhile is skipped, not a failure
            holders = ArrayList<PhotoUser>().also { list -> for (u in users) list += u }
        }
        if (holders.isNotEmpty()) deliver { for (u in holders) u.photoDropped() }
    }

    /** The application the memory callback is registered with (one per process; tests make a new one each time). */
    private var watching: java.lang.ref.WeakReference<Context>? = null

    /**
     * Drops the decoded picture, and has the drawables let go of their photos and textures, when the keyboard is hidden or the
     * system is short of memory (once per application).
     */
    internal fun watchMemory(context: Context) {
        val app = context.applicationContext
        if (watching?.get() === app) return
        watching = java.lang.ref.WeakReference(app)
        app.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (shouldDrop(level)) drop()
            }
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = drop()
        })
    }

    /**
     * UI_HIDDEN (the keyboard went away) and anything stronger drop it: a hidden keyboard holds no picture, and showing it
     * again decodes the photo afresh (the plain colour shows for that moment). RUNNING_MODERATE keeps it.
     */
    @Suppress("DEPRECATION")
    internal fun shouldDrop(level: Int): Boolean =
        level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
}
