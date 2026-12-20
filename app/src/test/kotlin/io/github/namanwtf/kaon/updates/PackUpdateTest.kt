package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.langpacks.LanguagePackCatalog
import io.github.namanwtf.kaon.langpacks.LanguagePackStore
import io.github.namanwtf.kaon.langpacks.PackFileKind
import io.github.namanwtf.kaon.translate.ModelStore
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.updater.ErrorKind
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A pack downloaded from language-packs-1 on a phone whose Kaon now names language-packs-2, which added files (the next-word
 * tables, and Malayalam's Latin-letters table and rules): the files that kept their pin stay and count; the pack types as before;
 * Settings offers the new files as an update, and a tap downloads only those, from the new release. While language-packs-2 is
 * not published, a file the first release carries byte for byte comes from there (its `fallback` line), a new file is "not
 * available yet" without an error, and a pack that was usable stays so.
 */
class PackUpdateTest {
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    private val files = LinkedHashMap<String, Pair<ByteArray, ByteArray>>()

    /** The files of the first release: every file but the next-word tables and Malayalam's Latin-letters files. */
    private val firstRelease = LinkedHashSet<String>()

    private fun catalogText(fallbackPin: (String, String) -> String = { _, sha -> sha }): String {
        val tsv = StringBuilder("# fake\nrelease\tlanguage-packs-2\n")
        val fallbacks = StringBuilder()
        fun row(pack: String, layouts: String, kind: String, path: String) {
            val local = path.substringAfterLast('/')
            val raw = "$local of the fake catalog ".repeat(200).toByteArray()
            val packed = gz(raw)
            val name = "$local.gz"
            files[name] = packed to raw
            tsv.append("$pack\t$layouts\t$kind\t$name\t${hex(packed)}\t${packed.size}\t${hex(raw)}\t${raw.size}\tapp/src/main/assets/$path\n")
            val old = kind != "nextword" && !(pack == "ml" && (kind == "translit" || kind == "rules"))
            if (old && firstRelease.add(name)) fallbacks.append("fallback\tlanguage-packs-1\t$name\t${fallbackPin(name, hex(packed))}\t${packed.size}\n")
        }
        row("ml", "ml_inscript,ml_translit_qwerty", "dictionary", "dicts/ml.kdic")
        row("ml", "ml_inscript,ml_translit_qwerty", "nextword", "dicts/ml.kdp")
        row("ml", "ml_inscript,ml_translit_qwerty", "translit", "translit/ml.tsv")
        row("ml", "ml_inscript,ml_translit_qwerty", "rules", "translit/ml.rules")
        row("ml", "ml_inscript,ml_translit_qwerty", "emoji", "emoji/names_ml.txt")
        row("vi", "vi_qwerty", "dictionary", "dicts/vi.kdic")
        row("vi", "vi_qwerty", "nextword", "dicts/vi.kdp")
        row("vi", "vi_qwerty", "emoji", "emoji/names_vi.txt")
        row("hr", "hr_qwertz", "dictionary", "dicts/sh.kdic")
        row("hr", "hr_qwertz", "nextword", "dicts/sh.kdp")
        row("hr", "hr_qwertz", "emoji", "emoji/names_hr.txt")
        row("bs", "bs_qwertz", "dictionary", "dicts/sh.kdic")
        row("bs", "bs_qwertz", "nextword", "dicts/sh.kdp")
        row("bs", "bs_qwertz", "emoji", "emoji/names_bs.txt")
        return tsv.append(fallbacks).toString()
    }

    private var catalog: LanguagePackCatalog = LanguagePackCatalog.parse(ByteArrayInputStream(catalogText().toByteArray()))

    private val root: File = Files.createTempDirectory("packupdate").toFile()
    private var store = LanguagePackStore(File(root, "langpacks"), catalog)
    private val requested = ArrayList<String>()

    /** What each release holds on github.com: both published, by default. */
    private val published = mutableMapOf("language-packs-1" to firstRelease.toSet(), "language-packs-2" to files.keys.toSet())

    /** A file whose server answers with an error (as an HTTP status) instead of its bytes. */
    private val broken = mutableMapOf<String, Int>()

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
            val tag = url.substringBeforeLast('/').substringAfterLast('/')
            val name = url.substringAfterLast('/')
            val fails = broken[name]
            val body = if (fails == null && name in published[tag].orEmpty()) files[name]?.first else null
            return object : HttpResponse {
                override val status = fails ?: if (body == null) 404 else 200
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
    private val notes = ArrayList<String?>()
    private var nextWords = true

    /** As the app makes it (LanguagePacksController.create): the catalog's release, then a file's fallback release. */
    private fun controller(): LanguagePacksController {
        val c = catalog
        val pins = c.packs.flatMap { it.files }.associateBy { it.name }
        return LanguagePacksController(
            store = store,
            downloader = { dir, list ->
                ModelDownloader(Fetcher(http), dir, list, { LanguagePackSource.url(c.release, it) }, freeBytes = { Long.MAX_VALUE },
                    fallbackUrl = { name -> pins[name]?.let(c::fallbackFor)?.let { LanguagePackSource.url(it, name) } })
            },
            background = Executor { queue += it },
            onMain = { it() },
            addLayout = { added += it },
            onPublished = { notes += it },
            nextWords = { nextWords },
        )
    }

    /** A file as a download of language-packs-1 left it: unpacked, with its pin note (the pin did not change). */
    private fun alreadyThere(vararg localNames: String) {
        store.root.mkdirs()
        for (localName in localNames) {
            File(store.root, localName).writeBytes(files["$localName.gz"]!!.second)
            File(store.root, localName + ModelStore.NOTE_SUFFIX).writeText(catalog.file(localName)!!.sha256)
        }
    }

    private fun names() = requested.map { it.removePrefix("https://github.com/namanwtf/kaon/releases/download/") }

    private fun LanguagePacksController.state(id: String) = packs.single { it.id == id }.state

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun aPackOfTheFirstReleaseTypesAsBeforeAndOffersTheNextWordTableAsAnUpdate() {
        alreadyThere("vi.kdic", "names_vi.txt")
        val vi = catalog.pack("vi")!!
        assertFalse(store.installed("vi"))
        assertTrue(store.usable("vi"), "its dictionary and emoji names are all the layout needs")
        assertEquals(listOf("vi.kdic", "names_vi.txt"), vi.neededFor("vi_qwerty").map { it.localName })
        val c = controller()
        runBackground()
        val s = assertIs<PackState.Ready>(c.state("vi"))
        assertEquals(listOf(PackFileKind.NEXT_WORDS), s.missing)
        assertEquals(catalog.file("vi.kdp")!!.bytes, s.update)
        assertTrue(c.packs.single { it.id == "vi" }.readyFor("vi_qwerty"))
        assertTrue(requested.isEmpty(), "nothing is fetched before a tap")
        c.download("vi", null)
        assertEquals(PackState.Downloading(0, s.update), c.state("vi"), "only the update counts")
        runBackground()
        assertEquals(listOf("language-packs-2/vi.kdp.gz"), names())
        assertEquals(PackState.Ready(store.bytesOnDisk("vi")), c.state("vi"))
        assertTrue(store.installed("vi"))
        assertTrue(added.isEmpty())
    }

    @Test
    fun aLatinLettersLayoutNeedsItsTableButTheInscriptLayoutDoesNot() {
        alreadyThere("ml.kdic", "names_ml.txt")
        val c = controller()
        runBackground()
        val ml = c.packs.single { it.id == "ml" }
        val s = assertIs<PackState.Ready>(ml.state)
        assertEquals(listOf(PackFileKind.NEXT_WORDS, PackFileKind.TRANSLIT, PackFileKind.RULES), s.missing)
        assertTrue(ml.readyFor("ml_inscript"))
        assertFalse(ml.readyFor("ml_translit_qwerty"), "it cannot write the script without its table")
        c.download("ml", thenAdd = "ml_translit_qwerty")
        runBackground()
        // what the layout needs first, then the next-word table
        assertEquals(listOf("ml.tsv.gz", "ml.rules.gz", "ml.kdp.gz"), requested.map { it.substringAfterLast('/') })
        assertEquals(listOf("ml_translit_qwerty"), added)
        assertTrue(c.packs.single { it.id == "ml" }.readyFor("ml_translit_qwerty"))
    }

    @Test
    fun aPackNeverDownloadedIsMissing() {
        val c = controller()
        runBackground()
        assertEquals(PackState.Missing, c.state("vi"))
        assertFalse(store.usable("vi"))
        assertEquals(catalog.pack("vi")!!.files, store.missing("vi"))
    }

    // deleting one of the packs that share a dictionary (P1: the others still type with it)

    @Test
    fun deletingBosnianKeepsTheDictionaryCroatianOfTheFirstReleaseStillUses() {
        alreadyThere("sh.kdic", "names_hr.txt", "names_bs.txt")
        assertTrue(store.usable("hr") && store.usable("bs"))
        assertFalse(store.installed("hr"), "no next-word table: a pack of the first release")
        assertTrue(store.remove("bs"))
        assertTrue(store.usable("hr"), "Croatian still has its dictionary")
        assertFalse(File(store.root, "names_bs.txt").exists())
        assertFalse(store.usable("bs"))
    }

    @Test
    fun deletingBosnianKeepsTheSharedFilesOfACroatianPackOfTheSecondRelease() {
        alreadyThere("sh.kdic", "sh.kdp", "names_hr.txt", "names_bs.txt")
        assertTrue(store.installed("hr") && store.installed("bs"))
        assertTrue(store.remove("bs"))
        assertTrue(store.installed("hr"), "its dictionary and next-word table stay")
        assertFalse(File(store.root, "names_bs.txt").exists())
    }

    @Test
    fun deletingTheLastPackOfASharedDictionaryDeletesIt() {
        alreadyThere("sh.kdic", "sh.kdp", "names_bs.txt")
        assertTrue(store.remove("bs"))
        assertFalse(File(store.root, "sh.kdic").exists())
        assertFalse(File(store.root, "sh.kdp").exists())
    }

    // before language-packs-2 is published (P2: "not available yet", never an error, a usable pack stays usable)

    @Test
    fun theUpdateOfAPackOfTheFirstReleaseBeforeTheNewReleaseIsPublishedIsNotAvailableYet() {
        published.remove("language-packs-2")
        alreadyThere("vi.kdic", "names_vi.txt")
        val c = controller()
        runBackground()
        c.download("vi", null)
        runBackground()
        assertEquals(listOf("language-packs-2/vi.kdp.gz"), names(), "a new file never comes from the first release")
        val s = assertIs<PackState.Ready>(c.state("vi"), "still on the phone, not failed")
        assertTrue(s.notPublished)
        assertEquals(null, s.error)
        assertEquals(listOf(PackFileKind.NEXT_WORDS), s.missing)
        assertTrue(c.packs.single { it.id == "vi" }.readyFor("vi_qwerty"))
        // the note stays when the screen comes back, and goes with Dismiss
        c.refresh()
        runBackground()
        assertTrue(assertIs<PackState.Ready>(c.state("vi")).notPublished)
        c.dismiss("vi")
        assertEquals(PackState.Ready(store.bytesOnDisk("vi"), catalog.file("vi.kdp")!!.bytes, listOf(PackFileKind.NEXT_WORDS)), c.state("vi"))
    }

    @Test
    fun bosnianBesideACroatianPackOfTheFirstReleaseWhenNoReleaseIsPublishedIsNotAvailableYet() {
        published.clear()
        alreadyThere("sh.kdic", "names_hr.txt")
        val c = controller()
        runBackground()
        c.download("bs", thenAdd = "bs_qwertz")
        runBackground()
        assertEquals(PackState.NotPublished, c.state("bs"), "not an HTTP 404 error")
        assertEquals(listOf("language-packs-2/names_bs.txt.gz", "language-packs-1/names_bs.txt.gz"), names())
        assertTrue(added.isEmpty())
        assertEquals(listOf<String?>("language-packs-2"), notes)
        assertTrue(store.usable("hr"))
    }

    @Test
    fun bosnianBesideACroatianPackOfTheFirstReleaseComesFromTheFirstRelease() {
        published.remove("language-packs-2")
        alreadyThere("sh.kdic", "names_hr.txt")
        val c = controller()
        runBackground()
        c.download("bs", thenAdd = "bs_qwertz")
        runBackground()
        assertEquals(listOf("language-packs-2/names_bs.txt.gz", "language-packs-1/names_bs.txt.gz", "language-packs-2/sh.kdp.gz"), names())
        val s = assertIs<PackState.Ready>(c.state("bs"))
        assertTrue(s.notPublished, "its next-word table is not available yet")
        assertEquals(listOf("bs_qwertz"), added)
    }

    @Test
    fun aLatinLettersLayoutOverAMalayalamPackOfTheFirstReleaseIsNotAvailableYet() {
        published.remove("language-packs-2")
        alreadyThere("ml.kdic", "names_ml.txt")
        val c = controller()
        runBackground()
        c.download("ml", thenAdd = "ml_translit_qwerty")
        runBackground()
        assertEquals(listOf("language-packs-2/ml.tsv.gz"), names(), "its table is new: only the new release has it")
        val ml = c.packs.single { it.id == "ml" }
        val s = assertIs<PackState.Ready>(ml.state, "Malayalam's InScript layout still types with its pack")
        assertTrue(s.notPublished)
        assertTrue(ml.readyFor("ml_inscript"))
        assertFalse(ml.readyFor("ml_translit_qwerty"))
        assertTrue(added.isEmpty())
        assertEquals(listOf<String?>("language-packs-2"), notes)
    }

    @Test
    fun aFreshLatinLettersLayoutWithOnlyTheFirstReleasePublishedIsNotAvailableYetAndLeavesNothing() {
        published.remove("language-packs-2")
        val c = controller()
        runBackground()
        c.download("ml", thenAdd = "ml_translit_qwerty")
        runBackground()
        // its table, which only the new release has, is asked for first: nothing of the first release is fetched
        assertEquals(listOf("language-packs-2/ml.tsv.gz"), names())
        assertEquals(PackState.NotPublished, c.state("ml"), "not an HTTP 404 error")
        assertEquals(listOf<String?>("language-packs-2"), notes)
        assertTrue(added.isEmpty())
        assertEquals(emptyList(), store.root.list().orEmpty().toList(), "no file left on the phone")
    }

    @Test
    fun aFileThatArrivedIsDeletedWhenTheNextOneIsNotPublishedAndThePackCannotType() {
        // a new release published in part: the table came, the rules are "not found" before a byte of them arrived
        published["language-packs-2"] = setOf("ml.tsv.gz")
        published.remove("language-packs-1")
        val c = controller()
        runBackground()
        c.download("ml", thenAdd = "ml_translit_qwerty")
        runBackground()
        assertEquals(listOf("language-packs-2/ml.tsv.gz", "language-packs-2/ml.rules.gz"), names())
        assertEquals(PackState.NotPublished, c.state("ml"))
        assertEquals(emptyList(), store.root.list().orEmpty().toList(), "the table it brought is deleted again")
        assertTrue(added.isEmpty())
    }

    @Test
    fun aFileTheInscriptPackAlreadyHadStaysWhenTheLatinLettersFilesAreNotPublished() {
        published.remove("language-packs-2")
        alreadyThere("ml.kdic")
        val c = controller()
        runBackground()
        c.download("ml", thenAdd = "ml_translit_qwerty")
        runBackground()
        assertEquals(PackState.NotPublished, c.state("ml"))
        assertTrue(File(store.root, "ml.kdic").exists(), "only what this download brought goes")
    }

    // an optional file that fails for another reason: noted, the pack types and its layout is added

    @Test
    fun aNextWordTableThatFailsIsNotedAndTheLayoutIsStillAdded() {
        broken["vi.kdp.gz"] = 500
        val c = controller()
        runBackground()
        c.download("vi", thenAdd = "vi_qwerty")
        runBackground()
        val s = assertIs<PackState.Ready>(c.state("vi"))
        assertEquals(ErrorKind.HTTP, s.error?.kind)
        assertEquals("500", s.error?.detail)
        assertFalse(s.notPublished)
        assertEquals(listOf(PackFileKind.NEXT_WORDS), s.missing)
        assertEquals(listOf("vi_qwerty"), added)
        assertEquals(listOf<String?>(null), notes)
        assertTrue(store.usable("vi"))
    }

    @Test
    fun aRequiredFileThatFailsAddsNothing() {
        broken["names_vi.txt.gz"] = 500
        val c = controller()
        runBackground()
        c.download("vi", thenAdd = "vi_qwerty")
        runBackground()
        assertEquals(ErrorKind.HTTP, assertIs<PackState.Failed>(c.state("vi")).error.kind)
        assertTrue(added.isEmpty())
        assertTrue(notes.isEmpty())
    }

    // the files of the first release from there (P2: the owner may publish language-packs-2 late)

    @Test
    fun withOnlyTheFirstReleasePublishedAPackTypesAsIn0133WithoutItsNewFiles() {
        published.remove("language-packs-2")
        val c = controller()
        runBackground()
        c.download("vi", thenAdd = "vi_qwerty")
        runBackground()
        assertEquals(
            listOf(
                "language-packs-2/vi.kdic.gz", "language-packs-1/vi.kdic.gz",
                "language-packs-2/names_vi.txt.gz", "language-packs-1/names_vi.txt.gz",
                "language-packs-2/vi.kdp.gz",
            ),
            names(),
        )
        val s = assertIs<PackState.Ready>(c.state("vi"))
        assertTrue(s.notPublished)
        assertEquals(null, s.error)
        assertEquals(listOf(PackFileKind.NEXT_WORDS), s.missing)
        assertTrue(store.usable("vi"))
        assertEquals(listOf("vi_qwerty"), added)
        // the same pins: the files are the ones the new release will carry
        assertTrue(catalog.pack("vi")!!.core.all(store::inPlace))
    }

    @Test
    fun withBothReleasesPublishedEverythingComesFromTheNewOne() {
        val c = controller()
        runBackground()
        c.download("vi", thenAdd = "vi_qwerty")
        runBackground()
        assertEquals(listOf("language-packs-2/vi.kdic.gz", "language-packs-2/names_vi.txt.gz", "language-packs-2/vi.kdp.gz"), names())
        assertEquals(PackState.Ready(store.bytesOnDisk("vi")), c.state("vi"))
        assertEquals(listOf<String?>(null), notes)
    }

    @Test
    fun aFallbackLineWhosePinIsNotTheFilesIsRefused() {
        files.clear()
        firstRelease.clear()
        catalog = LanguagePackCatalog.parse(ByteArrayInputStream(catalogText { name, sha -> if (name == "vi.kdic.gz") "0".repeat(64) else sha }.toByteArray()))
        store = LanguagePackStore(File(root, "langpacks"), catalog)
        published["language-packs-1"] = firstRelease.toSet()
        published.remove("language-packs-2")
        assertNull(catalog.fallbackFor(catalog.file("vi.kdic")!!))
        assertEquals("language-packs-1", catalog.fallbackFor(catalog.file("names_vi.txt")!!))
        assertNull(catalog.fallbackFor(catalog.file("vi.kdp")!!), "a new file has no fallback")
        val c = controller()
        runBackground()
        c.download("vi", thenAdd = "vi_qwerty")
        runBackground()
        assertEquals(listOf("language-packs-2/vi.kdic.gz"), names(), "the first release is not asked for it")
        assertEquals(PackState.NotPublished, c.state("vi"))
        assertTrue(added.isEmpty())
    }

    // "Next-word suggestions in downloaded languages" off: no table is downloaded or offered

    @Test
    fun withTheNextWordSwitchOffNoTableIsDownloadedOrOffered() {
        nextWords = false
        alreadyThere("vi.kdic", "names_vi.txt")
        val c = controller()
        runBackground()
        assertEquals(PackState.Ready(store.bytesOnDisk("vi")), c.state("vi"), "no update offered")
        assertFalse(PackFileKind.NEXT_WORDS in c.packs.single { it.id == "ml" }.kinds)
        c.download("ml", thenAdd = "ml_inscript")
        runBackground()
        assertFalse(requested.any { it.endsWith(".kdp.gz") }, "$requested")
        assertEquals(listOf("ml_inscript"), added)
    }
}
