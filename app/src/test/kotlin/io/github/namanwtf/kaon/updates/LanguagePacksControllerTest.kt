package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.langpacks.LanguagePackCatalog
import io.github.namanwtf.kaon.langpacks.LanguagePackStore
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
import kotlin.test.assertTrue

/**
 * Settings, Languages' pack downloads with a tiny fake catalog (docs/MULTILANGUAGE.md, "Language packs"): nothing is fetched
 * before a tap; a tap fetches every file of the pack from Kaon's release `language-packs-1`, checks it against its pin, unpacks
 * it, and only then switches the layout on; a file that is not the pinned one is refused and adds nothing; Cancel leaves
 * nothing; Delete removes the pack but keeps a dictionary another pack on the phone still uses. No network.
 */
class LanguagePacksControllerTest {
    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    /** Release name to (packed bytes, unpacked bytes). */
    private val files = LinkedHashMap<String, Pair<ByteArray, ByteArray>>()

    private val catalog: LanguagePackCatalog = run {
        val tsv = StringBuilder("# fake\nrelease\tlanguage-packs-1\n")
        fun row(pack: String, layouts: String, kind: String, path: String) {
            val local = path.substringAfterLast('/')
            val raw = "$local of the fake catalog ".repeat(300).toByteArray()
            val packed = gz(raw)
            files["$local.gz"] = packed to raw
            tsv.append("$pack\t$layouts\t$kind\t$local.gz\t${hex(packed)}\t${packed.size}\t${hex(raw)}\t${raw.size}\tapp/src/main/assets/$path\n")
        }
        row("bn", "bn_inscript,bn_translit_qwerty", "dictionary", "dicts/bn.kdic")
        row("bn", "bn_inscript,bn_translit_qwerty", "translit", "translit/bn.tsv")
        row("bn", "bn_inscript,bn_translit_qwerty", "rules", "translit/bn.rules")
        row("bn", "bn_inscript,bn_translit_qwerty", "emoji", "emoji/names_bn.txt")
        row("hr", "hr_qwertz", "dictionary", "dicts/sh.kdic")
        row("hr", "hr_qwertz", "emoji", "emoji/names_hr.txt")
        row("bs", "bs_qwertz", "dictionary", "dicts/sh.kdic")
        row("bs", "bs_qwertz", "emoji", "emoji/names_bs.txt")
        LanguagePackCatalog.parse(ByteArrayInputStream(tsv.toString().toByteArray()))
    }

    private val root: File = Files.createTempDirectory("langpacks").toFile()
    private val store = LanguagePackStore(File(root, "langpacks"), catalog)
    private val requested = ArrayList<String>()
    private var tamper: String? = null
    private var published = true
    /** Runs inside the download thread, at the request of this file (a Delete that comes while it downloads). */
    private var during: Pair<String, () -> Unit>? = null

    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            requested += url
            val name = url.substringAfterLast('/')
            during?.let { (file, action) -> if (file == name) { during = null; action() } }
            val body = files[name]?.first?.takeIf { published }
                ?.let { if (name == tamper) it.copyOf().also { b -> b[b.size / 2] = (b[b.size / 2] + 1).toByte() } else it }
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
    /** What the controller told the keyboard's notice of the release: its tag when not published, null when a pack came. */
    private val publishedNotes = ArrayList<String?>()
    private val added = ArrayList<String>()
    private var changes = 0
    private var watch: () -> Unit = {}

    private fun controller() = LanguagePacksController(
        store = store,
        downloader = { dir, list -> ModelDownloader(Fetcher(http), dir, list, { LanguagePackSource.url(catalog.release, it) }, freeBytes = { Long.MAX_VALUE }) },
        background = Executor { queue += it },
        onMain = { it(); watch() },
        addLayout = { added += it },
        onChanged = { changes++ },
        disk = if (separateDisk) Executor { diskQueue += it } else Executor { queue += it },
        onPublished = { publishedNotes += it },
    )

    private fun state(c: LanguagePacksController, id: String) = c.packs.single { it.id == id }.state

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun nothingIsFetchedBeforeATapAndEveryPackShowsWhatItHoldsAndWeighs() {
        val c = controller()
        runBackground()
        assertTrue(requested.isEmpty())
        assertFalse(store.root.exists(), "and nothing is written")
        val bn = c.packs.single { it.id == "bn" }
        assertEquals(PackState.Missing, bn.state)
        assertEquals(listOf("bn_inscript", "bn_translit_qwerty"), bn.layouts)
        assertEquals(4, bn.files)
        assertEquals(catalog.pack("bn")!!.downloadBytes, bn.downloadBytes)
        assertEquals(catalog.pack("bn")!!.diskBytes, bn.diskBytes)
        assertEquals(c.packs.single { it.id == "hr" }, c.packOf("hr_qwertz"))
        assertEquals(null, c.packOf("en_qwerty"), "a layout of 0.1.30 has no pack")
    }

    @Test
    fun aTapDownloadsVerifiesAndUnpacksThePackThenAddsTheLayout() {
        val c = controller()
        runBackground()
        val seen = LinkedHashSet<String>()
        watch = {
            (state(c, "bn") as? PackState.Downloading)?.file?.let { seen += it }
            assertTrue(added.isEmpty() || state(c, "bn") is PackState.Ready, "the layout is never added before the pack is there")
        }
        c.download("bn", thenAdd = "bn_inscript")
        assertIs<PackState.Downloading>(state(c, "bn"))
        assertTrue(c.busy)
        assertTrue(added.isEmpty())
        runBackground()
        watch = {}
        assertIs<PackState.Ready>(state(c, "bn"))
        assertEquals(listOf("bn_inscript"), added)
        assertEquals(1, changes, "the keyboard is told")
        assertEquals(4, requested.size, "$requested")
        assertTrue(requested.all { it.startsWith("https://github.com/namanwtf/kaon/releases/download/language-packs-1/") }, "$requested")
        // what the layout needs first (InScript: the dictionary and emoji names), then the Latin-letters files
        assertEquals(listOf("bn.kdic.gz", "names_bn.txt.gz", "bn.tsv.gz", "bn.rules.gz"), seen.toList(), "the progress names each file")
        for (f in catalog.pack("bn")!!.files) {
            assertTrue(File(store.root, f.localName).readBytes().contentEquals(files[f.name]!!.second), f.name)
            assertEquals(f.unpackedSha256, hex(File(store.root, f.localName).readBytes()))
        }
        assertTrue(store.installed("bn"))
        assertEquals(setOf("bn.kdic", "bn.tsv", "bn.rules", "names_bn.txt"), store.verifiedFiles().keys)
        // a new screen finds it again on the disk
        val again = controller()
        runBackground()
        assertIs<PackState.Ready>(state(again, "bn"))
    }

    @Test
    fun aFileThatIsNotThePinnedOneIsRefusedAndTheLanguageIsNotAdded() {
        tamper = "bn.tsv.gz"
        val c = controller()
        c.download("bn", thenAdd = "bn_translit_qwerty")
        runBackground()
        val s = assertIs<PackState.Failed>(state(c, "bn"))
        assertEquals(ErrorKind.CHECKSUM_MISMATCH, s.error.kind)
        assertTrue(added.isEmpty(), "a refused download adds no language")
        assertFalse(store.installed("bn"))
        assertFalse(File(store.root, "bn.tsv").exists(), "a refused file is not kept")
        assertEquals(0, changes)
        // with the right file a second tap fetches what is still missing only
        tamper = null
        requested.clear()
        c.dismiss("bn")
        c.download("bn", thenAdd = "bn_translit_qwerty")
        runBackground()
        assertIs<PackState.Ready>(state(c, "bn"))
        assertEquals(listOf("bn_translit_qwerty"), added)
        assertTrue("bn.tsv.gz" in requested.map { it.substringAfterLast('/') })
        assertFalse("bn.kdic.gz" in requested.map { it.substringAfterLast('/') }, "already verified: $requested")
    }

    @Test
    fun aFileChangedOnThePhoneCountsAsMissing() {
        val c = controller()
        c.download("bn", thenAdd = null)
        runBackground()
        assertTrue(store.installed("bn"))
        assertTrue(added.isEmpty(), "Download alone adds no layout")
        File(store.root, "bn.kdic").writeBytes(ByteArray(10))
        assertFalse(store.installed("bn"))
        assertFalse("bn.kdic" in store.verifiedFiles())
    }

    @Test
    fun cancelStopsAddsNothingAndLeavesNothing() {
        val c = controller()
        c.download("bn", thenAdd = "bn_inscript")
        c.cancel()
        assertEquals(PackState.Missing, state(c, "bn"))
        runBackground()
        assertEquals(PackState.Missing, state(c, "bn"))
        assertTrue(added.isEmpty())
        assertEquals(0, changes)
        assertFalse(store.installed("bn"))
        assertTrue(store.root.listFiles().orEmpty().none { it.name.endsWith(".part") || it.name.endsWith(".tmp") })
    }

    @Test
    fun beforeTheReleaseExistsTheDownloadSaysSoAndAddsNothing() {
        published = false
        val c = controller()
        c.download("bn", thenAdd = "bn_inscript")
        runBackground()
        assertEquals(PackState.NotPublished, state(c, "bn"))
        assertEquals(1, requested.size, "only the first file is asked for")
        assertTrue(added.isEmpty())
        assertFalse(c.busy)
        assertEquals(listOf<String?>("language-packs-1"), publishedNotes, "the keyboard's notice then says: not available yet")
        c.dismiss("bn")
        runBackground()
        assertEquals(PackState.Missing, state(c, "bn"))
        published = true
        c.download("bn", thenAdd = "bn_inscript")
        runBackground()
        assertIs<PackState.Ready>(state(c, "bn"))
        assertEquals(listOf("language-packs-1", null), publishedNotes, "and offers the download again once a pack came")
    }

    @Test
    fun deletingAPackWhileAnotherThatSharesItsDictionaryDownloadsKeepsTheDictionary() {
        separateDisk = true
        val c = controller()
        c.download("bs", thenAdd = "bs_qwertz")
        runBackground()
        assertIs<PackState.Ready>(state(c, "bs"))
        // Croatian comes (it needs only its emoji names: sh.kdic is there); while its thread fetches them, Bosnian is deleted
        during = "names_hr.txt.gz" to {
            c.remove("bs")
            runDisk()
        }
        c.download("hr", thenAdd = "hr_qwertz")
        runBackground()
        assertEquals(PackState.Missing, state(c, "bs"))
        assertIs<PackState.Ready>(state(c, "hr"), "the dictionary Croatian is downloading with stayed")
        assertTrue(File(store.root, "sh.kdic").isFile)
        assertFalse(File(store.root, "names_bs.txt").exists())
    }

    @Test
    fun deleteRemovesThePackButKeepsADictionaryAnotherPackStillUses() {
        val c = controller()
        c.download("hr", thenAdd = "hr_qwertz")
        runBackground()
        requested.clear()
        c.download("bs", thenAdd = "bs_qwertz")
        runBackground()
        assertEquals(listOf("names_bs.txt.gz"), requested.map { it.substringAfterLast('/') }, "the shared dictionary is there")
        assertIs<PackState.Ready>(state(c, "bs"))
        c.remove("hr")
        runBackground()
        assertEquals(PackState.Missing, state(c, "hr"))
        assertIs<PackState.Ready>(state(c, "bs"))
        assertTrue(File(store.root, "sh.kdic").isFile, "Bosnian still uses it")
        assertFalse(File(store.root, "names_hr.txt").exists())
        assertFalse(File(store.root, "names_hr.txt" + ModelStore.NOTE_SUFFIX).exists())
        c.remove("bs")
        runBackground()
        assertEquals(emptyList(), store.root.listFiles().orEmpty().map { it.name }, "nothing of either is left")
        assertEquals(4, changes)
    }

    @Test
    fun everyFileOfTheRealCatalogFitsTheDownloadersLimits() {
        val real = javaClass.classLoader!!.getResourceAsStream("assets/" + LanguagePackCatalog.ASSET)
            ?: File("src/main/assets/" + LanguagePackCatalog.ASSET).inputStream()
        val all = real.use { LanguagePackCatalog.parse(it) }
        for (p in all.packs) for (f in p.files) {
            val mf = LanguagePacksController.modelFile(f)
            assertTrue(mf.pinned && mf.maxBytes >= f.bytes && mf.exactBytes == f.unpackedBytes && mf.localName == f.localName, "$f")
        }
        assertEquals(ModelDownloader.PIN_SUFFIX, ModelStore.NOTE_SUFFIX)
    }
}
