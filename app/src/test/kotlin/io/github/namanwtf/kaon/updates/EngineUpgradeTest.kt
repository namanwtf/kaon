package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.translate.EnginePin
import io.github.namanwtf.kaon.translate.EngineStore
import io.github.namanwtf.kaon.translate.ModelCatalog
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.translate.OlderEngine
import io.github.namanwtf.kaon.translation.TranslationModels
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.updater.CancelToken
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.PickedFile
import io.github.namanwtf.kaon.updater.PickedFilesClient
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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A phone on 0.1.37 with translate-engine-1 and languages of translate-models-1, updated to this build (docs/TRANSLATE.md,
 * "Updating from 0.1.37"): translation keeps working with nothing fetched, the pinned engine (translate-engine-2) is offered and
 * comes only on a tap, a new language brings it, and while it is not published a first-release language may still bring
 * translate-engine-1, also imported in the offline edition. A fake catalog of three languages: hi and ta of the first release,
 * es new in translate-models-2.
 */
class EngineUpgradeTest {
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    private val files = LinkedHashMap<String, ByteArray>()

    private val catalog: ModelCatalog = run {
        val tsv = StringBuilder("release\ttranslate-models-2\n")
        for (lang in listOf("hi", "ta", "es")) for (d in listOf("en-$lang", "$lang-en")) {
            val c = d.replace("-", "")
            for ((kind, name) in listOf("model" to "model.$c.intgemm.alphas.bin", "vocab" to "vocab.$c.spm", "lex" to "lex.50.50.$c.s2t.bin")) {
                val raw = "$kind of $d ".repeat(200).toByteArray()
                val packed = gz(raw)
                files["$name.gz"] = packed
                tsv.append("$d\ttiny\t$kind\t$name.gz\t${hex(packed)}\t${packed.size}\t${raw.size}\n")
            }
            if (lang != "es") tsv.append("fallback\ttranslate-models-1\t$d\n")
        }
        ModelCatalog.parse(ByteArrayInputStream(tsv.toString().toByteArray()))
    }

    private val name = "libkaontranslate-x86_64.so"
    private val engine1Bytes = "engine one ".repeat(300).toByteArray()
    private val engine2Bytes = "engine two, one service ".repeat(150).toByteArray()
    private val engine1 = OlderEngine("translate-engine-1", EnginePin("x86_64", name, hex(engine1Bytes), engine1Bytes.size.toLong()))
    private val engine2 = EnginePin("x86_64", name, hex(engine2Bytes), engine2Bytes.size.toLong())

    private val root: File = Files.createTempDirectory("engine-upgrade").toFile()
    private val folder = File(root, "translate")
    private val store = ModelStore(folder, catalog)
    /** The engine as this build sees it: translate-engine-2 pinned, translate-engine-1 accepted. */
    private val engineStore = EngineStore(folder, engine2, listOf(engine1))

    private val requested = ArrayList<String>()
    private var engine2Published = true
    private var engine2Tampered = false
    private var models2Published = true

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
            val file = url.substringAfterLast('/')
            val release = url.substringBeforeLast('/').substringAfterLast('/')
            val body: ByteArray? = when {
                file == name && release == "translate-engine-1" -> engine1Bytes
                file == name && release == "translate-engine-2" && engine2Published ->
                    if (engine2Tampered) engine2Bytes.copyOf().also { it[10] = 'X'.code.toByte() } else engine2Bytes
                release == "translate-models-1" && !file.contains("enes") && !file.contains("esen") -> files[file]
                release == "translate-models-2" && models2Published -> files[file]
                else -> null
            }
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

    private fun controller(client: HttpClient = http) = TranslationModelsController(
        store = store,
        catalog = catalog,
        downloader = { dir, list ->
            ModelDownloader(
                Fetcher(client), dir, list, { TranslationModelSource.url(catalog.release, it) }, freeBytes = { Long.MAX_VALUE },
                fallbackUrl = { TranslationModelsController.fallbackUrl(catalog, it) },
            )
        },
        engineStore = engineStore,
        engineDownloader = { dir, list -> ModelDownloader(Fetcher(client), dir, list, { TranslationEngineSource.url("translate-engine-2", it) }, freeBytes = { Long.MAX_VALUE }) },
        olderEngineDownloader = { release, dir, list ->
            ModelDownloader(Fetcher(client), dir, list, { TranslationEngineSource.url(release, it) }, freeBytes = { Long.MAX_VALUE })
        },
        background = Executor { queue += it },
        onMain = { it() },
        supported = true,
        disk = Executor { queue += it },
    )

    private fun state(c: TranslationModelsController, code: String) = c.languages.single { it.code == code }.state

    /** What 0.1.37 left on the phone: [codes] from translate-models-1 and translate-engine-1, each with its pin note. */
    private fun phoneOn0137(vararg codes: String) {
        val t = CancelToken()
        for (code in codes) for (m in catalog.language(code)!!.directions) {
            ModelDownloader(Fetcher(http), store.dir(m.direction), m.files.map(TranslationModelsController::modelFile), { TranslationModelSource.url("translate-models-1", it) }, freeBytes = { Long.MAX_VALUE })
                .download(t)
        }
        val e = engine1.pin
        ModelDownloader(Fetcher(http), engineStore.dir, listOf(ModelFile(e.name, e.sha256, e.bytes, e.bytes, exactBytes = e.bytes)), { TranslationEngineSource.url("translate-engine-1", it) }, freeBytes = { Long.MAX_VALUE })
            .download(t)
        File(engineStore.dir, name).setReadOnly()
        requested.clear()
    }

    @AfterTest
    fun cleanUp() {
        root.setWritable(true)
        root.walkBottomUp().forEach { it.setWritable(true) }
        root.deleteRecursively()
    }

    /** The owner's case: engine-1 and en-hi on the phone, the update installed: Hindi still translates, nothing is fetched. */
    @Test
    fun engineOneAndHindiStillTranslateAfterTheUpdateAndNothingIsFetched() {
        phoneOn0137("hi")
        val c = controller()
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        assertEquals(listOf("hi"), TranslationModels.usable(engineStore, store), "the keyboard offers Translate for Hindi")
        assertEquals(engine1.pin, engineStore.installedPin())
        assertEquals(engine1.pin.sha256, engineStore.verifiedFile()?.let(EngineStore::sha256), "the engine's process loads it")
        val info = c.engine!!
        assertTrue(info.onPhone && info.older, "the engine card says it is there, with the update offered")
        assertEquals(engine2.bytes, info.bytes, "the update's size")
        // a first-release language brings no engine; a new one brings the pinned one
        assertEquals(false, info.comesWith(c.languages.single { it.code == "ta" }))
        assertEquals(true, info.comesWith(c.languages.single { it.code == "es" }))
        assertTrue(requested.isEmpty(), "nothing was fetched: $requested")
        c.refresh()
        runBackground()
        assertTrue(requested.isEmpty() && queue.isEmpty(), "nothing by itself, ever")
    }

    @Test
    fun theUpdateComesOnlyOnATapAndOnlyTheEngine() {
        phoneOn0137("hi")
        val c = controller()
        runBackground()
        c.updateEngine()
        assertIs<LanguageModelState.Downloading>(c.engine!!.update)
        assertTrue(c.busy)
        runBackground()
        assertEquals(listOf("https://github.com/namanwtf/kaon/releases/download/translate-engine-2/$name"), requested)
        assertTrue(engineStore.installed())
        assertNull(engineStore.olderInstalled())
        val info = c.engine!!
        assertTrue(info.onPhone && !info.older)
        assertEquals(LanguageModelState.Missing, info.update)
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        assertEquals(listOf("hi"), TranslationModels.usable(engineStore, store))
        c.updateEngine()
        runBackground()
        assertEquals(1, requested.size, "nothing more to update")
    }

    @Test
    fun aFailedUpdateLeavesEngineOneTranslating() {
        phoneOn0137("hi")
        engine2Tampered = true
        val c = controller()
        runBackground()
        c.updateEngine()
        runBackground()
        val failed = assertIs<LanguageModelState.Failed>(c.engine!!.update)
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, failed.error.kind)
        assertEquals(engine1.pin, engineStore.installedPin(), "the old engine is still there")
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        c.dismiss(io.github.namanwtf.kaon.ui.state.TranslationHost.ENGINE)
        assertEquals(LanguageModelState.Missing, c.engine!!.update)
        // not published yet: said calmly, translation as it was
        engine2Tampered = false
        engine2Published = false
        c.updateEngine()
        runBackground()
        assertEquals(LanguageModelState.NotPublished, c.engine!!.update)
        assertEquals(engine1.pin, engineStore.installedPin())
    }

    @Test
    fun aFirstReleaseLanguageComesWithoutAnEngineANewOneBringsThePinnedEngineFirst() {
        phoneOn0137("hi")
        val c = controller()
        runBackground()
        c.download("ta")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "ta"))
        assertTrue(requested.none { it.endsWith("/$name") }, "Tamil runs on engine-1: no engine fetched: $requested")
        requested.clear()
        c.download("es")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "es"))
        assertEquals("https://github.com/namanwtf/kaon/releases/download/translate-engine-2/$name", requested.first(), "its release asked first")
        assertEquals("https://github.com/namanwtf/kaon/releases/download/translate-engine-2/$name", requested.last())
        assertTrue(engineStore.installed())
        assertEquals(listOf("hi", "ta", "es"), TranslationModels.usable(engineStore, store))
    }

    @Test
    fun aNewLanguageWithEngineOneWaitsForThePinnedEngine() {
        phoneOn0137("hi")
        engine2Published = false
        val c = controller()
        runBackground()
        c.download("es")
        runBackground()
        assertEquals(LanguageModelState.NotPublished, state(c, "es"), "engine-1 is never fetched for a new language")
        assertEquals(1, requested.size, "only the pinned engine's first byte: $requested")
        assertEquals(engine1.pin, engineStore.installedPin())
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
    }

    /** A phone with no engine while translate-engine-2 is not published: Hindi still comes, with translate-engine-1, as in 0.1.37. */
    @Test
    fun withoutAnEngineAFirstReleaseLanguageBringsEngineOneWhileTheNewOneIsNotPublished() {
        engine2Published = false
        models2Published = false
        val c = controller()
        runBackground()
        c.download("hi")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        assertEquals(engine1.pin, engineStore.installedPin())
        assertTrue(c.engine!!.older)
        assertTrue(requested.any { "/translate-engine-1/" in it } && requested.all { "/translate-models-2/" in it || "/translate-models-1/" in it || it.endsWith("/$name") })
        // a new language still says the pinned engine is not there
        c.download("es")
        runBackground()
        assertEquals(LanguageModelState.NotPublished, state(c, "es"))
    }

    /** The offline edition: an imported translate-engine-1 file is accepted for a first-release language. */
    @Test
    fun theOfflineEditionImportsEngineOne() {
        val picked = ArrayList<PickedFile>()
        for (m in catalog.language("hi")!!.directions) for (f in m.files) {
            val bytes = files.getValue(f.name)
            picked += PickedFile(f.name, bytes.size.toLong()) { ByteArrayInputStream(bytes) }
        }
        picked += PickedFile("libkaontranslate-x86_64 (1).so", engine1Bytes.size.toLong()) { ByteArrayInputStream(engine1Bytes) }
        // what the offline edition's transport is: the picked files, matched by their pins, nothing online
        var asked = 0
        val offline = object : HttpClient {
            override fun get(url: String, headers: Map<String, String>): HttpResponse {
                asked++
                val all = catalog.languages.flatMap { it.directions }.flatMap { it.files }.map(TranslationModelsController::modelFile) +
                    listOf(engine2, engine1.pin).map { ModelFile(it.name, it.sha256, it.bytes, it.bytes, exactBytes = it.bytes) }
                // the transport is made per file list; here one client that knows both engines by the release in the link
                val release = url.substringBeforeLast('/').substringAfterLast('/')
                val files = all.filter { it.name != name || it.sha256 == (if (release == "translate-engine-1") engine1.pin.sha256 else engine2.sha256) }
                return PickedFilesClient(files) { picked }.get(url, headers)
            }
        }
        val c = controller(offline)
        runBackground()
        val hi = c.languages.single { it.code == "hi" }
        assertTrue(c.engine!!.comesWith(hi))
        assertEquals("translate-engine-1", c.engine!!.olderRelease, "the import names the older release as well")
        c.download("hi")
        runBackground()
        assertIs<LanguageModelState.Ready>(state(c, "hi"))
        assertEquals(engine1.pin, engineStore.installedPin())
        assertTrue(requested.isEmpty() && asked > 0, "nothing online")
    }
}
