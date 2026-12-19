package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.langpacks.LanguagePackCatalog
import io.github.namanwtf.kaon.langpacks.LanguagePackStore
import io.github.namanwtf.kaon.langpacks.PackFileKind
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.LanguagePackSource
import io.github.namanwtf.kaon.updater.ModelDownloader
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
 * A pack downloaded from language-packs-1 on a phone whose Kaon now names language-packs-2, which added files (the next-word
 * table, and Malayalam's Latin-letters table and rules): the files that kept their pin stay and count; the pack types as before;
 * Settings offers the new files as an update, and a tap downloads only those, from the new release.
 */
class PackUpdateTest {
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    private val files = LinkedHashMap<String, Pair<ByteArray, ByteArray>>()

    private val catalog: LanguagePackCatalog = run {
        val tsv = StringBuilder("# fake\nrelease\tlanguage-packs-2\n")
        fun row(pack: String, layouts: String, kind: String, path: String) {
            val local = path.substringAfterLast('/')
            val raw = "$local of the fake catalog ".repeat(200).toByteArray()
            val packed = gz(raw)
            files["$local.gz"] = packed to raw
            tsv.append("$pack\t$layouts\t$kind\t$local.gz\t${hex(packed)}\t${packed.size}\t${hex(raw)}\t${raw.size}\tapp/src/main/assets/$path\n")
        }
        row("ml", "ml_inscript,ml_translit_qwerty", "dictionary", "dicts/ml.kdic")
        row("ml", "ml_inscript,ml_translit_qwerty", "nextword", "dicts/ml.kdp")
        row("ml", "ml_inscript,ml_translit_qwerty", "translit", "translit/ml.tsv")
        row("ml", "ml_inscript,ml_translit_qwerty", "rules", "translit/ml.rules")
        row("ml", "ml_inscript,ml_translit_qwerty", "emoji", "emoji/names_ml.txt")
        row("vi", "vi_qwerty", "dictionary", "dicts/vi.kdic")
        row("vi", "vi_qwerty", "nextword", "dicts/vi.kdp")
        row("vi", "vi_qwerty", "emoji", "emoji/names_vi.txt")
        LanguagePackCatalog.parse(ByteArrayInputStream(tsv.toString().toByteArray()))
    }

    private val root: File = Files.createTempDirectory("packupdate").toFile()
    private val store = LanguagePackStore(File(root, "langpacks"), catalog)
    private val requested = ArrayList<String>()

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
            val body = files[url.substringAfterLast('/')]?.first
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
    private val added = ArrayList<String>()

    private fun controller() = LanguagePacksController(
        store = store,
        downloader = { dir, list -> ModelDownloader(Fetcher(http), dir, list, { LanguagePackSource.url(catalog.release, it) }, freeBytes = { Long.MAX_VALUE }) },
        background = Executor { queue += it },
        onMain = { it() },
        addLayout = { added += it },
    )

    /** A file as a download of language-packs-1 left it: unpacked, with its pin note (the pin did not change). */
    private fun alreadyThere(localName: String) {
        store.root.mkdirs()
        File(store.root, localName).writeBytes(files["$localName.gz"]!!.second)
        File(store.root, localName + ModelStore.NOTE_SUFFIX).writeText(catalog.file(localName)!!.sha256)
    }

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun aPackOfTheFirstReleaseTypesAsBeforeAndOffersTheNextWordTableAsAnUpdate() {
        alreadyThere("vi.kdic")
        alreadyThere("names_vi.txt")
        val vi = catalog.pack("vi")!!
        assertFalse(store.installed("vi"))
        assertTrue(store.usable("vi"), "its dictionary and emoji names are all the layout needs")
        assertEquals(listOf("vi.kdic", "names_vi.txt"), vi.neededFor("vi_qwerty").map { it.localName })
        val c = controller()
        runBackground()
        val s = assertIs<PackState.Ready>(c.packs.single { it.id == "vi" }.state)
        assertEquals(listOf(PackFileKind.NEXT_WORDS), s.missing)
        assertEquals(catalog.file("vi.kdp")!!.bytes, s.update)
        assertTrue(c.packs.single { it.id == "vi" }.readyFor("vi_qwerty"))
        assertTrue(requested.isEmpty(), "nothing is fetched before a tap")
        c.download("vi", null)
        assertEquals(PackState.Downloading(0, s.update), c.packs.single { it.id == "vi" }.state, "only the update counts")
        runBackground()
        assertEquals(listOf("https://github.com/namanwtf/kaon/releases/download/language-packs-2/vi.kdp.gz"), requested)
        assertEquals(PackState.Ready(store.bytesOnDisk("vi")), c.packs.single { it.id == "vi" }.state)
        assertTrue(store.installed("vi"))
        assertTrue(added.isEmpty())
    }

    @Test
    fun aLatinLettersLayoutNeedsItsTableButTheInscriptLayoutDoesNot() {
        alreadyThere("ml.kdic")
        alreadyThere("names_ml.txt")
        val c = controller()
        runBackground()
        val ml = c.packs.single { it.id == "ml" }
        val s = assertIs<PackState.Ready>(ml.state)
        assertEquals(listOf(PackFileKind.NEXT_WORDS, PackFileKind.TRANSLIT, PackFileKind.RULES), s.missing)
        assertTrue(ml.readyFor("ml_inscript"))
        assertFalse(ml.readyFor("ml_translit_qwerty"), "it cannot write the script without its table")
        c.download("ml", thenAdd = "ml_translit_qwerty")
        runBackground()
        assertEquals(listOf("ml.kdp.gz", "ml.tsv.gz", "ml.rules.gz"), requested.map { it.substringAfterLast('/') })
        assertEquals(listOf("ml_translit_qwerty"), added)
        assertTrue(c.packs.single { it.id == "ml" }.readyFor("ml_translit_qwerty"))
    }

    @Test
    fun aPackNeverDownloadedIsMissing() {
        val c = controller()
        runBackground()
        assertEquals(PackState.Missing, c.packs.single { it.id == "vi" }.state)
        assertFalse(store.usable("vi"))
        assertEquals(catalog.pack("vi")!!.files, store.missing("vi"))
    }
}
