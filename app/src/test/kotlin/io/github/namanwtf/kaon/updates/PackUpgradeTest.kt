package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.ime.cjk.ConversionDictionary
import io.github.namanwtf.kaon.ime.cjk.Converter
import io.github.namanwtf.kaon.langpacks.LanguagePackCatalog
import io.github.namanwtf.kaon.langpacks.LanguagePackStore
import io.github.namanwtf.kaon.langpacks.PackFileKind
import io.github.namanwtf.kaon.langpacks.PackFlavor
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.LanguagePackSource
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.PickedFile
import io.github.namanwtf.kaon.updater.PickedFilesClient
import io.github.namanwtf.kaon.updater.PredictionPackSource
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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A phone on 0.1.37 with prediction-packs-1's English model and language-packs-3's Chinese dictionary, updated to this build,
 * whose catalogs pin newer versions of both (docs/UPDATES.md, "Updating keeps what is on the phone"): the files on the phone
 * stay in use with nothing fetched, the newer version is offered quietly and comes only on a tap; while the newer release is
 * not published a phone without the file still gets the older one, and the offline edition imports the older file too. Fake
 * catalogs of the same shape as the real ones (their `older` lines).
 */
class PackUpgradeTest {
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    /** Release/file name to the packed bytes it serves. */
    private val served = HashMap<String, ByteArray>()

    private val en1 = "the English model of prediction-packs-1 ".repeat(400).toByteArray()
    private val en2 = "the English model of prediction-packs-2, with more pairs ".repeat(500).toByteArray()
    private val es = "the Spanish model, the same in both releases ".repeat(300).toByteArray()

    private val models: LanguagePackCatalog = run {
        val tsv = StringBuilder("release\tprediction-packs-2\n")
        for ((lang, raw) in listOf("en" to en2, "es" to es)) {
            val packed = gz(raw)
            served["prediction-packs-2/$lang.kdlm.gz"] = packed
            tsv.append("$lang\t$lang\tprediction\t$lang.kdlm.gz\t${hex(packed)}\t${packed.size}\t${hex(raw)}\t${raw.size}\ttools/dicts/predpacks/$lang.kdlm.gz\n")
        }
        served["prediction-packs-1/es.kdlm.gz"] = served.getValue("prediction-packs-2/es.kdlm.gz")
        val old = gz(en1)
        served["prediction-packs-1/en.kdlm.gz"] = old
        tsv.append("older\tprediction-packs-1\ten.kdlm.gz\t${hex(old)}\t${old.size}\t${en1.size}\n")
        LanguagePackCatalog.parse(ByteArrayInputStream(tsv.toString().toByteArray()), PackFlavor.PREDICTION)
    }

    /** language-packs-3's Chinese dictionary: a real conversion dictionary (this build's, standing in for the older one). */
    private val zh3 = File("src/main/assets/dicts/zh.kconv").readBytes()
    private val zh4 = "the Chinese dictionary of language-packs-4 ".repeat(500).toByteArray()

    private val packs: LanguagePackCatalog = run {
        val tsv = StringBuilder("release\tlanguage-packs-4\n")
        val packed = gz(zh4)
        served["language-packs-4/zh.kconv.gz"] = packed
        tsv.append("zh\tzh_pinyin\tdictionary\tzh.kconv.gz\t${hex(packed)}\t${packed.size}\t${hex(zh4)}\t${zh4.size}\tapp/src/main/assets/dicts/zh.kconv\n")
        val old = gz(zh3)
        served["language-packs-3/zh.kconv.gz"] = old
        tsv.append("older\tlanguage-packs-3\tzh.kconv.gz\t${hex(old)}\t${old.size}\t${zh3.size}\n")
        LanguagePackCatalog.parse(ByteArrayInputStream(tsv.toString().toByteArray()))
    }

    private val root: File = Files.createTempDirectory("pack-upgrade").toFile()
    private val modelStore = LanguagePackStore(File(root, "predictionpacks"), models)
    private val packStore = LanguagePackStore(File(root, "langpacks"), packs)

    private val requested = ArrayList<String>()
    private var newPublished = true
    private var newTampered = false

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
            val key = url.substringBeforeLast('/').substringAfterLast('/') + "/" + url.substringAfterLast('/')
            val isNew = key.startsWith("prediction-packs-2/") || key.startsWith("language-packs-4/")
            val body = served[key]?.takeIf { !isNew || newPublished }
                ?.let { if (isNew && newTampered) it.copyOf().also { b -> b[b.size / 2] = (b[b.size / 2] + 1).toByte() } else it }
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
    private fun runBackground() { while (queue.isNotEmpty()) queue.removeAt(0).run() }

    private fun controller(store: LanguagePackStore, url: (String, String) -> String, client: (List<io.github.namanwtf.kaon.updater.ModelFile>) -> HttpClient = { http }) =
        LanguagePacksController(
            store = store,
            downloader = { dir, list -> ModelDownloader(Fetcher(client(list)), dir, list, { url(store.catalog.release, it) }, freeBytes = { Long.MAX_VALUE }) },
            background = Executor { queue += it },
            onMain = { it() },
            addLayout = {},
            disk = Executor { queue += it },
            olderDownloader = { release, dir, list -> ModelDownloader(Fetcher(client(list)), dir, list, { url(release, it) }, freeBytes = { Long.MAX_VALUE }) },
        )

    private fun predictions(client: (List<io.github.namanwtf.kaon.updater.ModelFile>) -> HttpClient = { http }) =
        controller(modelStore, PredictionPackSource::url, client)

    private fun state(c: LanguagePacksController, id: String) = c.packs.single { it.id == id }.state

    /** What 0.1.37 left on the phone: the file from its release, verified against that release's pin, with the pin note. */
    private fun phoneOn0137(store: LanguagePackStore, id: String, release: String, url: (String, String) -> String) {
        val f = store.catalog.pack(id)!!.files.single()
        val older = store.catalog.olderFor(f).single { it.release == release }
        ModelDownloader(Fetcher(http), store.root, listOf(LanguagePacksController.olderFile(f, older)), { url(release, it) }, freeBytes = { Long.MAX_VALUE })
            .download(CancelToken())
        requested.clear()
    }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** The owner's case: the English model of 0.1.37 on the phone, the update installed: it suggests as before, nothing is fetched. */
    @Test
    fun theOlderEnglishModelStaysInUseNothingIsFetchedAndTheNewerOneIsOffered() {
        phoneOn0137(modelStore, "en", "prediction-packs-1", PredictionPackSource::url)
        val c = predictions()
        runBackground()
        // what the keyboard reads (PredictionPacks.files): the file on the phone, as it was
        val file = assertNotNull(modelStore.verifiedFiles()["en.kdlm"], "the keyboard still has the English model")
        assertContentEquals(en1, file.readBytes())
        assertTrue(modelStore.usable("en"))
        val s = assertIs<PackState.Ready>(state(c, "en"))
        assertEquals(listOf(PackFileKind.PREDICTION), s.missing, "the newer model is offered")
        assertEquals(listOf(PackFileKind.PREDICTION), s.older)
        assertEquals(models.pack("en")!!.downloadBytes, s.update)
        assertEquals(listOf(PackFileKind.PREDICTION), s.stored(listOf(PackFileKind.PREDICTION)), "on the phone, not missing")
        assertEquals(PackState.Missing, state(c, "es"))
        assertTrue(requested.isEmpty(), "nothing was fetched: $requested")
        c.refresh()
        runBackground()
        assertTrue(requested.isEmpty() && queue.isEmpty(), "nothing by itself, ever")
    }

    @Test
    fun theNewerModelComesOnlyOnATapFromItsOwnRelease() {
        phoneOn0137(modelStore, "en", "prediction-packs-1", PredictionPackSource::url)
        val c = predictions()
        runBackground()
        c.download("en", null)
        runBackground()
        assertTrue(requested.isNotEmpty() && requested.all { "/prediction-packs-2/en.kdlm.gz" in it }, "$requested")
        assertEquals(PackState.Ready(modelStore.bytesOnDisk("en")), state(c, "en"))
        assertContentEquals(en2, modelStore.verifiedFiles().getValue("en.kdlm").readBytes())
        assertTrue(modelStore.installed("en"))
    }

    /** The newer release not published yet, or its file not the pinned one (the whole file is hashed): the older model stays. */
    @Test
    fun aNewerModelThatDoesNotComeLeavesTheOlderOneInUse() {
        phoneOn0137(modelStore, "en", "prediction-packs-1", PredictionPackSource::url)
        val c = predictions()
        runBackground()
        newPublished = false
        c.download("en", null)
        runBackground()
        val s = assertIs<PackState.Ready>(state(c, "en"))
        assertTrue(s.notPublished && s.update > 0, "$s")
        assertContentEquals(en1, modelStore.verifiedFiles().getValue("en.kdlm").readBytes())
        newPublished = true
        newTampered = true
        c.dismiss("en")
        c.download("en", null)
        runBackground()
        val t = assertIs<PackState.Ready>(state(c, "en"))
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, t.error?.kind, "$t")
        assertContentEquals(en1, modelStore.verifiedFiles().getValue("en.kdlm").readBytes())
    }

    /** A phone without the model while prediction-packs-2 is not published: the older one comes, the newer is still offered. */
    @Test
    fun withoutAModelTheOlderOneComesWhileTheNewerReleaseIsNotPublished() {
        newPublished = false
        val c = predictions()
        runBackground()
        c.download("en", null)
        runBackground()
        val s = assertIs<PackState.Ready>(state(c, "en"))
        assertTrue(s.notPublished && s.older == listOf(PackFileKind.PREDICTION), "$s")
        assertContentEquals(en1, modelStore.verifiedFiles().getValue("en.kdlm").readBytes())
        assertTrue(requested.any { "/prediction-packs-1/en.kdlm.gz" in it }, "$requested")
        // a model that has no older version says the release is not there, as before
        c.download("es", null)
        runBackground()
        assertEquals(PackState.NotPublished, state(c, "es"))
    }

    /** A file under the older pin but of another size (cut short) is not the older model: it is not used. */
    @Test
    fun aFileWithTheOlderPinNoteButAnotherSizeIsNotUsed() {
        phoneOn0137(modelStore, "en", "prediction-packs-1", PredictionPackSource::url)
        val f = File(modelStore.root, "en.kdlm")
        f.writeBytes(f.readBytes().copyOf(100))
        assertEquals(null, modelStore.verifiedFiles()["en.kdlm"])
        val c = predictions()
        runBackground()
        assertEquals(PackState.Missing, state(c, "en"))
    }

    /** The Chinese dictionary of 0.1.37 on the phone: Pinyin still converts with it, nothing is fetched, the newer one is offered. */
    @Test
    fun theOlderChineseDictionaryKeepsChineseTyping() {
        phoneOn0137(packStore, "zh", "language-packs-3", LanguagePackSource::url)
        val c = controller(packStore, LanguagePackSource::url)
        runBackground()
        // what the keyboard reads (LanguagePacks.files, ready): the layout has its dictionary, the one on the phone
        val have = packStore.verifiedFiles()
        assertTrue(packs.pack("zh")!!.neededFor("zh_pinyin").all { it.localName in have }, "the Pinyin layout is ready")
        val dict = assertNotNull(ConversionDictionary.open(have.getValue("zh.kconv")))
        val converter = Converter(dict, japanese = false)
        assertEquals("中国", converter.best("zhongguo")?.text)
        assertEquals("你好", converter.best("nihao")?.text)
        val s = assertIs<PackState.Ready>(state(c, "zh"))
        assertEquals(listOf(PackFileKind.DICTIONARY), s.missing)
        assertEquals(listOf(PackFileKind.DICTIONARY), s.stored(packs.pack("zh")!!.kinds), "the dictionary is on the phone")
        assertTrue(requested.isEmpty(), "nothing was fetched: $requested")
        // the update, on a tap: the newer dictionary replaces it
        c.download("zh", null)
        runBackground()
        assertContentEquals(zh4, packStore.verifiedFiles().getValue("zh.kconv").readBytes())
        assertTrue(requested.all { "/language-packs-4/" in it }, "$requested")
    }

    /**
     * The offline edition: an imported older model (prediction-packs-1's, renamed by the browser) is accepted, checked against
     * the older pin; the newer one is still offered. Nothing goes online.
     */
    @Test
    fun theOfflineEditionImportsTheOlderModel() {
        val bytes = served.getValue("prediction-packs-1/en.kdlm.gz")
        val picked = listOf(PickedFile("en.kdlm (1).gz", bytes.size.toLong()) { ByteArrayInputStream(bytes) })
        val c = predictions { list -> PickedFilesClient(list) { picked } }
        runBackground()
        c.download("en", null)
        runBackground()
        val s = assertIs<PackState.Ready>(state(c, "en"))
        assertEquals(ErrorKind.NOT_IMPORTED, s.error?.kind, "the newer model was not among the files: $s")
        assertContentEquals(en1, modelStore.verifiedFiles().getValue("en.kdlm").readBytes())
        assertTrue(requested.isEmpty(), "nothing online")
        // a picked file that is neither version is never kept
        val other = gz("not a model ".repeat(50).toByteArray())
        val c2 = controller(LanguagePackStore(File(root, "other"), models), PredictionPackSource::url) { list ->
            PickedFilesClient(list) { listOf(PickedFile("es.kdlm.gz", other.size.toLong()) { ByteArrayInputStream(other) }) }
        }
        runBackground()
        c2.download("es", null)
        runBackground()
        assertIs<PackState.Failed>(state(c2, "es"))
    }
}
