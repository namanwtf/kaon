package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.translate.Direction
import io.github.namanwtf.kaon.translate.EnginePin
import io.github.namanwtf.kaon.translate.EngineStore
import io.github.namanwtf.kaon.translate.ModelCatalog
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.TranslationEngineSource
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
 * file checked against its pin and unpacked, then counted as installed; a bad file is refused; Delete removes it. The engine
 * (a fake library under a pin of its own) comes first with the first language, from its own release, and only then. No network.
 */
class TranslationModelsControllerTest {
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    /** Every file of the fake catalog: release name to (packed bytes, unpacked bytes). */
    private val files = LinkedHashMap<String, Pair<ByteArray, ByteArray>>()

    private val catalog: ModelCatalog = run {
        val tsv = StringBuilder("# fake\nrelease\ttranslate-models-1\n")
        for (lang in listOf("hi", "es")) for (d in listOf("en-$lang", "$lang-en")) {
            val c = d.replace("-", "")
            for ((kind, name) in listOf("model" to "model.$c.intgemm.alphas.bin", "vocab" to "vocab.$c.spm", "lex" to "lex.50.50.$c.s2t.bin")) {
                val raw = "$kind of $d ".repeat(200).toByteArray()
                val packed = gz(raw)
                files["$name.gz"] = packed to raw
                tsv.append("$d\ttiny\t$kind\t$name.gz\t${hex(packed)}\t${packed.size}\t${raw.size}\n")
            }
        }
        ModelCatalog.parse(ByteArrayInputStream(tsv.toString().toByteArray()))
    }

    private val engineBytes = "engine code ".repeat(300).toByteArray()
    private val enginePin = EnginePin("x86_64", "libkaontranslate-x86_64.so", hex(engineBytes), engineBytes.size.toLong())

    private val root: File = Files.createTempDirectory("translate-models").toFile()
    private val store = ModelStore(File(root, "translate"), catalog)
    private val engineStore = EngineStore(File(root, "translate"), enginePin)
    private val requested = ArrayList<String>()
    private var tamper: String? = null
    /** The release is not there: every file answers 404. */
    private var published = true
    /** This one file answers 404 (a release with a file missing). */
    private var absent: String? = null
    /** The engine's release is not there (the models' is): the engine answers 404. */
    private var enginePublished = true
    /** Runs inside the download thread, at the request of this file (a Delete that comes while it downloads). */
    private var during: Pair<String, () -> Unit>? = null

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
            val name = url.substringAfterLast('/')
            during?.let { (file, action) -> if (file == name) { during = null; action() } }
            val stored = if (name == enginePin.name) engineBytes.takeIf { enginePublished } else files[name]?.first
            val body = stored?.takeIf { published && name != absent }?.let { if (name == tamper) it.copyOf().also { b -> b[b.size / 2] = (b[b.size / 2] + 1).toByte() } else it }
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
    /** Runs after every update the controller hands to the main thread. */
    private var watch: () -> Unit = {}

    private fun controller(supported: Boolean = true) = TranslationModelsController(
        store = store,
        catalog = catalog,
        downloader = { dir, list -> ModelDownloader(Fetcher(http), dir, list, { TranslationModelSource.url(catalog.release, it) }, freeBytes = { Long.MAX_VALUE }) },
        engineStore = engineStore,
        engineDownloader = { dir, list -> ModelDownloader(Fetcher(http), dir, list, { TranslationEngineSource.url("translate-engine-1", it) }, freeBytes = { Long.MAX_VALUE }) },
        background = Executor { queue += it },
        onMain = { it(); watch() },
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
        assertEquals(1, requested.size, "only the engine's first byte is asked for: $requested")
        assertEquals(enginePin.name, requested.single().substringAfterLast('/'))
        assertFalse(engineStore.dir.exists(), "and no engine is left behind (the probe writes nothing)")
        assertFalse(store.languageInstalled("hi"))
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
        assertEquals(8, requested.size, "a one-byte look at the engine, three files a direction, both directions, then the engine, nothing else: $requested")
        assertEquals("https://github.com/namanwtf/kaon/releases/download/translate-engine-1/libkaontranslate-x86_64.so", requested.first())
        assertEquals("https://github.com/namanwtf/kaon/releases/download/translate-engine-1/libkaontranslate-x86_64.so", requested.last())
        assertTrue(requested.drop(1).dropLast(1).all { it.startsWith("https://github.com/namanwtf/kaon/releases/download/translate-models-1/") }, "$requested")
        assertTrue(engineStore.installed())
        assertEquals(enginePin.sha256, engineStore.verifiedFile()?.let(EngineStore::sha256))
        assertFalse(
            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE in Files.getPosixFilePermissions(engineStore.file!!.toPath()),
            "code that is loaded is read-only",
        )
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
        assertEquals(listOf(enginePin.name, "lex.50.50.hien.s2t.bin.gz", enginePin.name), requested.map { it.substringAfterLast('/') }, "the engine's look, the file, and the engine, last")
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

    @Test
    fun theEngineComesWithTheFirstLanguageOnlyAndTheProgressNamesEachFile() {
        val c = controller()
        runBackground()
        // before any download the screen knows the engine is not there and what it weighs
        assertEquals(TranslationEngineInfoSnapshot(enginePin.bytes, false), c.engine!!.let { TranslationEngineInfoSnapshot(it.bytes, it.onPhone) })
        val seen = LinkedHashSet<String?>()
        var total = 0L
        watch = { (state(c, "hi") as? LanguageModelState.Downloading)?.let { seen += it.file; total = it.total } }
        c.download("hi")
        runBackground()
        watch = {}
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        // each progress names the file being fetched, the engine last; the total counts the engine and the models together
        assertEquals(catalog.language("hi")!!.directions.flatMap { d -> d.files.map { it.name } } + enginePin.name, seen.filterNotNull())
        assertEquals(enginePin.bytes + catalog.language("hi")!!.downloadBytes, total)
        assertTrue(c.engine!!.onPhone)
        requested.clear()
        c.download("es")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "es"))
        assertEquals(6, requested.size, "the second language brings its models only: $requested")
        assertTrue(requested.none { "translate-engine-1" in it })
    }

    private data class TranslationEngineInfoSnapshot(val bytes: Long, val onPhone: Boolean)

    @Test
    fun anEngineThatIsNotThePinnedOneIsRefusedAndNothingTranslates() {
        tamper = enginePin.name
        val c = controller()
        c.download("hi")
        runBackground()
        val s = assertIs<LanguageModelState.Failed>(state(c, "hi"))
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, s.error.kind)
        assertFalse(engineStore.installed())
        assertEquals(null, engineStore.verifiedFile())
        assertFalse(engineStore.file!!.exists(), "the refused file is not kept")
        assertEquals(8, requested.size, "the engine's look, the models, then the engine: $requested")
        assertEquals(0, changes)
        // the models stay, and the screen says they wait for the engine (Download engine, or Delete)
        assertTrue(c.languages.single { it.code == "hi" }.modelsOnPhone)
    }

    @Test
    fun anEngineNotPublishedYetStopsTheTapBeforeAnyModelComes() {
        enginePublished = false
        val c = controller()
        runBackground()
        c.download("hi")
        runBackground()
        assertEquals(LanguageModelState.NotPublished, state(c, "hi"), "calm, its own state: not a failure")
        assertEquals(listOf(enginePin.name), requested.map { it.substringAfterLast('/') }, "only the engine's first byte is asked for")
        assertFalse(store.languageInstalled("hi"), "no model is downloaded for an engine that is not there")
        assertFalse(engineStore.installed())
        assertFalse(c.languages.single { it.code == "hi" }.modelsOnPhone)
        // once the engine is published, Download brings everything
        enginePublished = true
        c.dismiss("hi")
        c.download("hi")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        assertTrue(engineStore.installed())
    }

    @Test
    fun modelsLeftWithoutTheEngineSaySoAndCanBeDeleted() {
        val c = controller()
        c.download("hi")
        runBackground()
        c.removeEngine()
        runBackground()
        enginePublished = false
        c.download("hi")
        runBackground()
        assertEquals(LanguageModelState.EngineNotPublished, state(c, "hi"), "the models are here; only the engine is not")
        assertFalse(engineStore.installed())
        assertFalse(engineStore.file!!.exists())
        assertTrue(store.languageInstalled("hi"), "the models stay")
        val hi = c.languages.single { it.code == "hi" }
        assertTrue(hi.modelsOnPhone)
        assertEquals(store.bytesOnDisk("hi"), hi.modelsBytes)
        // a screen that comes back shows them as on the phone, waiting for the engine
        c.dismiss("hi")
        runBackground()
        assertEquals(LanguageModelState.Missing, state(c, "hi"))
        assertTrue(c.languages.single { it.code == "hi" }.modelsOnPhone)
        // Delete takes them away
        c.remove("hi")
        runBackground()
        assertFalse(store.languageInstalled("hi"))
        assertFalse(c.languages.single { it.code == "hi" }.modelsOnPhone)
    }

    @Test
    fun whatsDownloadedListsModelsWaitingForTheEngineAndSaysTheLastLanguageTakesTheEngine() {
        val noPacks = object : io.github.namanwtf.kaon.ui.state.LanguagePacksHost {
            override val packs = emptyList<io.github.namanwtf.kaon.ui.state.PackRow>()
            override fun download(id: String, thenAdd: String?) {}
            override fun cancel() {}
            override fun remove(id: String) {}
            override fun dismiss(id: String) {}
            override fun refresh() {}
        }
        val c = controller()
        runBackground()
        c.download("hi")
        runBackground()
        val list = DownloadsList(noPacks, c, null)
        val hi = assertIs<io.github.namanwtf.kaon.ui.state.DownloadItem.Translation>(list.items.first())
        assertFalse(hi.needsEngine)
        assertEquals(c.engine!!.diskBytes, hi.engineGoesToo, "the only language: its Delete takes the engine too")
        assertEquals("translate-models-1", hi.release)
        c.download("es")
        runBackground()
        assertTrue(list.items.filterIsInstance<io.github.namanwtf.kaon.ui.state.DownloadItem.Translation>().all { it.engineGoesToo == 0L })
        // the engine deleted: the models stay listed, waiting for it, and can be deleted from there
        c.removeEngine()
        runBackground()
        val waiting = list.items.filterIsInstance<io.github.namanwtf.kaon.ui.state.DownloadItem.Translation>()
        assertEquals(listOf("hi", "es"), waiting.map { it.code })
        assertTrue(waiting.all { it.needsEngine && it.engineGoesToo == 0L && it.bytes > 0 })
        assertTrue(list.items.none { it is io.github.namanwtf.kaon.ui.state.DownloadItem.Engine })
        list.remove(waiting.first())
        runBackground()
        assertEquals(listOf("es"), list.items.filterIsInstance<io.github.namanwtf.kaon.ui.state.DownloadItem.Translation>().map { it.code })
    }

    @Test
    fun whileAnotherLanguageDownloadsTheListDoesNotSayTheEngineGoesToo() {
        val noPacks = object : io.github.namanwtf.kaon.ui.state.LanguagePacksHost {
            override val packs = emptyList<io.github.namanwtf.kaon.ui.state.PackRow>()
            override fun download(id: String, thenAdd: String?) {}
            override fun cancel() {}
            override fun remove(id: String) {}
            override fun dismiss(id: String) {}
            override fun refresh() {}
        }
        val c = controller()
        runBackground()
        c.download("hi")
        runBackground()
        val list = DownloadsList(noPacks, c, null)
        fun hi() = list.items.filterIsInstance<io.github.namanwtf.kaon.ui.state.DownloadItem.Translation>().single { it.code == "hi" }
        assertEquals(c.engine!!.diskBytes, hi().engineGoesToo)
        c.download("es") // not run yet: Spanish is downloading
        assertTrue(c.busy)
        assertEquals(0L, hi().engineGoesToo, "the engine stays while another language downloads (remove keeps it), so the dialog does not say it goes")
        runBackground()
        c.remove("es")
        runBackground()
        assertEquals(c.engine!!.diskBytes, hi().engineGoesToo, "the only language again, nothing downloading")
    }

    @Test
    fun deletingTheLastLanguageWhileAnotherDownloadsKeepsTheEngine() {
        separateDisk = true
        val c = controller()
        runBackground()
        c.download("hi")
        runBackground()
        assertTrue(engineStore.installed())
        // Spanish downloads; while its thread fetches its first file, Spanish is cancelled and Hindi, the last language on
        // the phone, deleted: the delete sees the download thread still running and keeps the engine
        during = files.keys.first { "enes" in it || "esen" in it } to {
            c.cancel()
            c.remove("hi")
            runDisk()
        }
        c.download("es")
        runBackground()
        assertFalse(store.languageInstalled("hi"))
        assertTrue(engineStore.installed(), "kept: a download was running when the last language went")
    }

    @Test
    fun anEngineChangedOnThePhoneIsNeverHandedToTheLoader() {
        val c = controller()
        c.download("hi")
        runBackground()
        assertTrue(engineStore.verifiedFile() != null)
        val f = engineStore.file!!
        f.setWritable(true)
        val bytes = f.readBytes()
        bytes[10] = (bytes[10] + 1).toByte()
        f.writeBytes(bytes) // same size, same note: only the full hash sees it
        assertTrue(engineStore.installed())
        assertEquals(null, engineStore.verifiedFile())
    }

    @Test
    fun deletingTheLastLanguageDeletesTheEngineAndDeletingTheEngineKeepsTheModels() {
        val c = controller()
        c.download("hi")
        runBackground()
        c.download("es")
        runBackground()
        c.remove("hi")
        runBackground()
        assertTrue(engineStore.installed(), "Spanish still needs it")
        c.remove("es")
        runBackground()
        assertFalse(engineStore.dir.exists(), "no language left: the engine goes too")
        assertEquals(false, c.engine!!.onPhone)
        // the engine alone deleted: the models stay, the language waits for the engine (and only the engine is fetched)
        c.download("hi")
        runBackground()
        c.removeEngine()
        runBackground()
        assertFalse(engineStore.dir.exists())
        assertEquals(LanguageModelState.Missing, state(c, "hi"))
        assertTrue(c.languages.single { it.code == "hi" }.modelsOnPhone)
        assertTrue(store.languageInstalled("hi"))
        requested.clear()
        c.download("hi")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        assertEquals(listOf(enginePin.name, enginePin.name), requested.map { it.substringAfterLast('/') }, "its look, then the engine")
    }

    @Test
    fun withoutAnEngineForThePhoneNothingIsFetched() {
        val c = TranslationModelsController(
            store = store,
            catalog = catalog,
            downloader = { dir, list -> ModelDownloader(Fetcher(http), dir, list, { TranslationModelSource.url(catalog.release, it) }, freeBytes = { Long.MAX_VALUE }) },
            engineStore = null,
            background = Executor { queue += it },
            onMain = { it() },
            supported = true,
            onChanged = { changes++ },
            disk = Executor { queue += it },
        )
        runBackground()
        c.download("hi")
        runBackground()
        assertTrue(requested.isEmpty())
        assertEquals(null, c.engine)
    }

    /**
     * The built-in catalog's release is translate-models-2; the models translate-models-1 carries byte for byte may come from
     * there while translate-models-2 is not published, the models it added only from translate-models-2.
     */
    @Test
    fun theFirstReleasesModelsMayComeFromThereTheNewOnesNot() {
        val catalog = io.github.namanwtf.kaon.translate.ModelCatalog.BUILT_IN
        assertEquals("translate-models-2", catalog.release)
        val hi = catalog.language("hi")!!.toLanguage.file(io.github.namanwtf.kaon.translate.FileKind.MODEL)
        assertEquals("https://github.com/namanwtf/kaon/releases/download/translate-models-1/${hi.name}", TranslationModelsController.fallbackUrl(catalog, hi.name))
        val ja = catalog.language("ja")!!.toLanguage.file(io.github.namanwtf.kaon.translate.FileKind.MODEL)
        assertEquals(null, TranslationModelsController.fallbackUrl(catalog, ja.name))
        assertEquals(null, TranslationModelsController.fallbackUrl(catalog, "not-a-model.gz"))
    }
}
