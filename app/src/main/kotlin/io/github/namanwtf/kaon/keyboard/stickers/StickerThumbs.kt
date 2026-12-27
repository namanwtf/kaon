package io.github.namanwtf.kaon.keyboard.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.util.concurrent.Executor

/**
 * The stickers' pictures as the panel and the strip draw them: decoded one at a time on [executor] (never the main thread), at
 * about [sizePx] (a power-of-two sample of the 256-pixel pictures, the cells being smaller), and kept in memory only while the
 * panel is open, at most [MAX_BYTES]: [clear] drops them all when it closes. Only the latest [MAX_QUEUE] asks wait: a quick
 * scroll past a hundred stickers decodes the ones it stops on, not all of them. [onReady] (main thread) redraws.
 */
class StickerThumbs(
    private val executor: Executor,
    private val main: (Runnable) -> Unit,
    private val onReady: () -> Unit,
) {
    /** The size the pictures are drawn at, in pixels (set by the panel's layout; 0 before it). */
    var sizePx = 0

    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val queue = ArrayDeque<Sticker>()
    private val waiting = HashSet<String>()
    private var running = false
    private var generation = 0

    /** [s]'s picture if it is decoded; otherwise null, and it is decoded (main thread). */
    fun get(s: Sticker): Bitmap? {
        cache.get(s.id)?.let { return it }
        if (sizePx <= 0 || !waiting.add(s.id)) return null
        queue.addLast(s)
        while (queue.size > MAX_QUEUE) waiting.remove(queue.removeFirst().id)
        pump()
        return null
    }

    private fun pump() {
        if (running) return
        val s = queue.removeFirstOrNull() ?: return
        running = true
        val gen = generation
        val target = sizePx
        executor.execute {
            val bmp = decode(s.file, target)
            main(Runnable {
                running = false
                waiting.remove(s.id)
                if (gen == generation && bmp != null) {
                    cache.put(s.id, bmp)
                    onReady()
                }
                if (gen == generation) pump()
            })
        }
    }

    /** Drops every picture and every ask (the panel closed, or memory is short). */
    fun clear() {
        generation++
        queue.clear()
        waiting.clear()
        running = false
        cache.evictAll()
    }

    companion object {
        const val MAX_BYTES = 6 shl 20
        const val MAX_QUEUE = 24

        /** [file] decoded at the smallest power-of-two sample still at least [target] pixels wide; null when it cannot be read. */
        fun decode(file: File, target: Int): Bitmap? = try {
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, b)
            var sample = 1
            while (b.outWidth / (sample * 2) >= target && b.outHeight / (sample * 2) >= target) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}
