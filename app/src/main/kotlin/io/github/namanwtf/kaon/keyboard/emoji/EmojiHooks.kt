package io.github.namanwtf.kaon.keyboard.emoji

import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Where the emoji data is read and how glyphs are probed: the real ones unless a test replaces them. */
object EmojiHooks {
    @Volatile
    var executorFactory: () -> Executor = {
        // no thread exists while nothing is being loaded: the single worker ends a few seconds after its last job
        ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "kaon-emoji").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 }
        }
    }

    @Volatile
    var probeFactory: () -> GlyphProbe = { GlyphProbe.system() }

    fun executor(): Executor = executorFactory()
    fun probe(): GlyphProbe = probeFactory()
}
