package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.translate.Direction
import io.github.namanwtf.kaon.translate.ModelCatalog
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.TranslationModelSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executor
import java.util.zip.GZIPOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Settings, Translation's downloads with a tiny fake catalog: a language is downloaded only on a tap, from Kaon's release, each
 * file checked against its pin and unpacked, then counted as installed; a bad file is refused; Delete removes it. No network.
 */
class TranslationModelsControllerTest {
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    /** Every file of the fake catalog: release name to (packed bytes, unpacked bytes). */
    private val files = LinkedHashMap<String, Pair<ByteArray, ByteArray>>()

    private val catalog: ModelCatalog = run {
        val tsv = StringBuilder("# fake\n")
        for (lang in listOf("hi", "es")) for (d in listOf("en-$lang", "$lang-en")) {
            val c = d.replace("-", "")
            for ((kind, name) in listOf("model" to "model.$c.intgemm.alphas.bin", "vocab" to "vocab.$c.spm", "lex" to "lex.50.50.$c.s2t.bin")) {
                val raw = "$kind of $d ".repeat(200).toByteArray()
                val packed = gz(raw)
                files["$name.gz"] = packed to raw
                tsv.append("$d\ttiny\t$kind\t$name.gz\t${hex(packed)}\t${packed.size}\t${raw.size}\tmodels/$d/$name.gz\n")
            }
        }
        ModelCatalog.parse(ByteArrayInputStream(tsv.toString().toByteArray()))
    }

    private val root: File = Files.createTempDirectory("translate-models").toFile()
    private val store = ModelStore(File(root, "translate"), catalog)
    private val requested = ArrayList<String>()
    private var tamper: String? = null
    /** The release is not there: every file answers 404. */
    private var published = true
    /** This one file answers 404 (a release with a file missing). */
    private var absent: String? = null

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
            val name = url.substringAfterLast('/')
            val body = files[name]?.takeIf { published && name != absent }?.first?.let { if (name == tamper) it.copyOf().also { b -> b[b.size / 2] = (b[b.size / 2] + 1).toByte() } else it }
            return object : HttpResponse {
                override val status = if (body == null) 404 else 200
                override val contentLength = body?.size?.toLong() ?: 0
                override fun header(name: String): String? = null
                override val body: InputStream get() = ByteArrayInputStream(body ?: ByteArray(0))
                override fun close() {}
            }
        }
    }

    private val queue = ArrayList<Runnable>()
    private val diskQueue = ArrayList<Runnable>()
    private var separateDisk = false
    private fun runBackground() { while (queue.isNotEmpty() || diskQueue.isNotEmpty()) (if (diskQueue.isNotEmpty()) diskQueue else queue).removeAt(0).run() }
    private fun runDisk() { while (diskQueue.isNotEmpty()) diskQueue.removeAt(0).run() }
    private var changes = 0

    private fun controller(supported: Boolean = true) = TranslationModelsController(
        store = store,
        catalog = catalog,
        downloader = { dir, list -> ModelDownloader(Fetcher(http), dir, list, TranslationModelSource::url, freeBytes = { Long.MAX_VALUE }) },
        background = Executor { queue += it },
        onMain = { it() },
        supported = supported,
        onChanged = { changes++ },
        disk = if (separateDisk) Executor { diskQueue += it } else Executor { queue += it },
    )

    private fun state(c: TranslationModelsController, code: String) = c.languages.single { it.code == code }.state

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun beforeTheReleaseExistsDownloadSaysSoCalmlyOnceAndTheKeyboardOffersNoTranslate() {
        published = false
        val c = controller()
        runBackground()
        c.download("hi")
        runBackground()
        assertEquals(LanguageModelState.NotPublished, state(c, "hi"), "its own state, not a failure")
        assertEquals(1, requested.size, "only the first file is asked for: $requested")
        assertFalse(c.busy)
        assertTrue(queue.isEmpty() && diskQueue.isEmpty(), "nothing is queued to try again")
        // the screen coming back looks at the disk only: no request, and the note stays until dismissed
        c.refresh()
        runBackground()
        assertEquals(1, requested.size, "no retry, no background request")
        assertEquals(LanguageModelState.NotPublished, state(c, "hi"))
        assertEquals(LanguageModelState.Missing, state(c, "es"))
        // nothing is on the phone, so the keyboard never shows its Translate button
        assertEquals(emptyList(), store.installedLanguages())
        val plain = io.github.namanwtf.kaon.ime.InputProfile.from(android.text.InputType.TYPE_CLASS_TEXT, 0, null, 0)
        assertFalse(io.github.namanwtf.kaon.ime.TranslateBar.allowedIn(plain, false, false, true, { true }, store::installedLanguages))
        c.dismiss("hi")
        runBackground()
        assertEquals(LanguageModelState.Missing, state(c, "hi"))
        // once the files are published, Download (a tap) works as always
        published = true
        c.download("hi")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
    }

    @Test
    fun aFileMissingFromAReleaseThatExistsIsAnErrorNotTheNotYetNote() {
        absent = files.keys.elementAt(1) // the second file of en-hi: the first one was there
        val c = controller()
        runBackground()
        c.download("hi")
        runBackground()
        val s = assertIs<LanguageModelState.Failed>(state(c, "hi"))
        assertEquals(ErrorKind.HTTP, s.error.kind)
        assertEquals("404", s.error.detail)
        assertFalse(TranslationModelsController.notPublished(s.error, firstFileFirst = true, arrived = true))
        assertTrue(TranslationModelsController.notPublished(s.error, firstFileFirst = true, arrived = false))
        assertFalse(TranslationModelsController.notPublished(s.error, firstFileFirst = false, arrived = false))
    }

    @Test
    fun nothingIsDownloadedBeforeATapAndEveryLanguageShowsItsSizes() {
        val c = controller()
        runBackground()
        assertTrue(requested.isEmpty(), "opening the screen asks nothing of the network")
        assertEquals(listOf("hi", "es"), c.languages.map { it.code })
        for (l in c.languages) {
            assertEquals(LanguageModelState.Missing, l.state)
            assertEquals(catalog.language(l.code)!!.downloadBytes, l.downloadBytes)
            assertEquals(catalog.language(l.code)!!.diskBytes, l.diskBytes)
        }
        assertFalse(store.root.exists(), "and creates nothing on the phone")
    }

    @Test
    fun aTapDownloadsBothDirectionsFromKaonsReleaseVerifiesAndUnpacksThem() {
        val c = controller()
        runBackground()
        c.download("hi")
        assertIs<LanguageModelState.Downloading>(state(c, "hi"))
        assertTrue(c.busy)
        c.download("es") // one at a time
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        assertEquals(LanguageModelState.Missing, state(c, "es"))
        assertEquals(6, requested.size, "three files a direction, both directions, nothing else: $requested")
        assertTrue(requested.all { it.startsWith("https://github.com/namanwtf/kaon/releases/download/translate-models-1/") }, "$requested")
        assertTrue(store.languageInstalled("hi"))
        assertTrue(store.installed(Direction("hi", "en")))
        assertEquals(1, changes, "the keyboard is told")
        // the files are unpacked under their own names, with their pin notes
        val model = catalog.model(Direction("en", "hi"))!!
        for (f in model.files) assertTrue(File(store.dir(model.direction), f.localName).readBytes().contentEquals(files[f.name]!!.second))
    }

    @Test
    fun aFileThatIsNotThePinnedOneIsRefusedAndTheLanguageIsNotInstalled() {
        val c = controller()
        tamper = "lex.50.50.hien.s2t.bin.gz"
        c.download("hi")
        runBackground()
        val s = assertIs<LanguageModelState.Failed>(state(c, "hi"))
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, s.error.kind)
        assertFalse(store.languageInstalled("hi"))
        assertFalse(File(store.dir(Direction("hi", "en")), "lex.50.50.hien.s2t.bin").exists(), "a refused file is not kept")
        assertEquals(0, changes)
        // Try again with the right file: the directions already downloaded are not fetched again
        tamper = null
        requested.clear()
        c.dismiss("hi")
        c.download("hi")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        assertEquals(listOf("lex.50.50.hien.s2t.bin.gz"), requested.map { it.substringAfterLast('/') })
    }

    @Test
    fun deleteRemovesTheLanguageFromThePhone() {
        val c = controller()
        c.download("es")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "es"))
        c.remove("es")
        runBackground()
        assertEquals(LanguageModelState.Missing, state(c, "es"))
        assertFalse(store.languageInstalled("es"))
        assertFalse(store.dir(Direction("en", "es")).exists())
        assertEquals(2, changes)
        // what is on the phone is found again by a new screen
        c.download("hi")
        runBackground()
        val again = controller()
        runBackground()
        assertIs<LanguageModelState.Ready>(state(again, "hi"))
        assertEquals(LanguageModelState.Missing, state(again, "es"))
    }

    @Test
    fun cancelStopsAndLeavesNothing() {
        val c = controller()
        c.download("hi")
        c.cancel()
        assertEquals(LanguageModelState.Missing, state(c, "hi"))
        runBackground()
        assertEquals(LanguageModelState.Missing, state(c, "hi"))
        assertFalse(store.languageInstalled("hi"))
        assertEquals(0, changes)
    }

    @Test
    fun onAPhoneThatCannotRunTheEngineNothingIsDownloaded() {
        val c = controller(supported = false)
        c.download("hi")
        runBackground()
        assertTrue(requested.isEmpty())
        assertEquals(LanguageModelState.Missing, state(c, "hi"))
    }

    @Test
    fun theStoreAndTheDownloaderAgreeOnThePinNote() {
        assertEquals(ModelDownloader.PIN_SUFFIX, ModelStore.NOTE_SUFFIX)
        // and every file of the real catalog fits the downloader's limits
        for (l in ModelCatalog.BUILT_IN.languages) for (m in l.directions) for (f in m.files) {
            val mf = TranslationModelsController.modelFile(f)
            assertTrue(mf.pinned && mf.maxBytes >= f.bytes && mf.maxUnpackedBytes == f.unpackedBytes && mf.localName == f.localName, "$f")
        }
    }

    @Test
    fun deletingALanguageDoesNotWaitBehindTheDownloadOfAnother() {
        separateDisk = true
        val c = controller()
        runBackground()
        c.download("hi")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        c.download("es")
        assertIs<LanguageModelState.Downloading>(state(c, "es"))
        // Spanish's download has not run yet (it would hold the download thread); Delete of Hindi answers meanwhile
        c.remove("hi")
        runDisk()
        assertEquals(LanguageModelState.Missing, state(c, "hi"), "deleted while Spanish still downloads")
        assertFalse(store.languageInstalled("hi"))
        assertIs<LanguageModelState.Downloading>(state(c, "es"))
        c.refresh()
        runDisk()
        assertIs<LanguageModelState.Downloading>(state(c, "es"), "a refresh does not disturb the download either")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "es"))
    }

    @Test
    fun deletingTheLanguageBeingDownloadedWaitsForItsDownloadToStop() {
        separateDisk = true
        val c = controller()
        runBackground()
        c.download("hi")
        c.remove("hi")
        assertTrue(diskQueue.isEmpty(), "queued after the download, not beside it")
        runBackground()
        assertEquals(LanguageModelState.Missing, state(c, "hi"))
        assertFalse(store.languageInstalled("hi"))
        assertFalse(store.dir(Direction("en", "hi")).exists(), "nothing of it stays")
    }
}
