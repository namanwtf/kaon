package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.ui.state.WritingHelpState
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.WritingHelpSource
import io.github.namanwtf.kaon.writing.WritingCatalog
import io.github.namanwtf.kaon.writing.WritingPrompt
import io.github.namanwtf.kaon.writing.WritingStore
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executor
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Settings, Writing help's download with a fake catalog of two models (the small one first, a larger one beside it) and a fake
 * release: Download fetches the small model and the engine; Larger model fetches the larger one only, which then takes the
 * small one's place; Delete removes everything. No network.
 */
class WritingHelpControllerTest {
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private val small = "small model ".repeat(100).toByteArray()
    private val large = "larger model ".repeat(300).toByteArray()
    private val engine = "engine code ".repeat(50).toByteArray()
    private val files = mapOf("small.gguf" to small, "granite-large.gguf" to large, "libkaonwriting-x86_64.so" to engine)

    private val catalog = WritingCatalog.parse(
        ByteArrayInputStream(
            ("release\twriting-help-2\n" +
                "model\tsmollm2-135m\tsmall.gguf\t${hex(small)}\t${small.size}\n" +
                "model\tgranite-4.0-350m\tgranite-large.gguf\t${hex(large)}\t${large.size}\n" +
                "engine\tx86_64\tlibkaonwriting-x86_64.so\t${hex(engine)}\t${engine.size}\n").toByteArray(),
        ),
    )

    private val root: File = Files.createTempDirectory("writing").toFile()
    private val store = WritingStore(File(root, "writing"), catalog, "x86_64")
    private val requested = ArrayList<String>()

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            val name = url.substringAfterLast('/')
            if (headers["Range"] == null) requested += name
            val whole = files[name]
            val body = if (whole != null && headers["Range"] == "bytes=0-0") whole.copyOf(1) else whole
            return object : HttpResponse {
                override val status = if (body == null) 404 else if (headers["Range"] != null) 206 else 200
                override val contentLength = body?.size?.toLong() ?: 0
                override fun header(name: String): String? = null
                override val body: InputStream get() = ByteArrayInputStream(body ?: ByteArray(0))
                override fun close() {}
            }
        }
    }

    private val queue = ArrayList<Runnable>()
    private fun runBackground() { while (queue.isNotEmpty()) queue.removeAt(0).run() }

    private fun controller() = WritingHelpController(
        store = store,
        downloader = { dir, list -> ModelDownloader(Fetcher(http), dir, list, { WritingHelpSource.url(catalog.release, it) }, freeBytes = { Long.MAX_VALUE }) },
        background = Executor { queue += it },
        onMain = { it() },
        supported = true,
    )

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun theSmallModelFirstThenTheLargerOneInItsPlaceThenDelete() {
        assertEquals(WritingPrompt.Template.CHATML, catalog.model.template)
        assertEquals(WritingPrompt.Template.GRANITE, catalog.larger!!.template)
        val c = controller()
        assertEquals(WritingHelpState.Missing, c.state)
        assertFalse(c.larger)
        assertEquals(large.size.toLong(), c.largerBytes)
        assertEquals((small.size + engine.size).toLong(), c.downloadBytes, "Download: the small model and the engine")

        c.download()
        runBackground()
        assertIs<WritingHelpState.Ready>(c.state)
        assertEquals(listOf("libkaonwriting-x86_64.so", "small.gguf"), requested)
        assertEquals(catalog.model, store.installedModel())
        assertFalse(c.usingLarger)

        // Larger model: only the model is missing now
        c.select(true)
        assertTrue(c.larger)
        assertTrue(c.modelMissing)
        assertFalse(c.engineMissing)
        assertEquals(large.size.toLong(), c.downloadBytes)
        // the confirmation dismissed: back to the model on the phone
        c.select(c.usingLarger)
        assertFalse(c.larger)
        assertFalse(c.modelMissing)

        c.select(true)
        c.download()
        runBackground()
        assertIs<WritingHelpState.Ready>(c.state)
        assertEquals(listOf("libkaonwriting-x86_64.so", "small.gguf", "granite-large.gguf"), requested, "the engine is not fetched again")
        assertTrue(c.usingLarger)
        assertEquals(catalog.larger, store.installedModel())
        assertFalse(File(store.root, "small.gguf").exists(), "the small model went once the larger one arrived")
        assertTrue(store.root.listFiles()!!.none { it.name.startsWith("small.gguf") }, "with its note")
        // the screen coming back keeps the larger one
        c.refresh()
        assertTrue(c.larger)

        c.remove()
        runBackground()
        assertEquals(WritingHelpState.Missing, c.state)
        assertFalse(c.larger)
        assertNull(store.installedModel())
        assertFalse(store.root.exists())
    }
}
