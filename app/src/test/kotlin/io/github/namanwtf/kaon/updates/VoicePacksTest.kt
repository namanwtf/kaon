package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.dictation.BuiltInEngine
import io.github.namanwtf.kaon.dictation.KeyboardVoiceEngine
import io.github.namanwtf.kaon.dictation.SpeechPackCatalog
import io.github.namanwtf.kaon.dictation.SpeechPacks
import io.github.namanwtf.kaon.dictation.VOICE_ABIS
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.ui.state.SpokenLanguage
import io.github.namanwtf.kaon.ui.state.VoicePacks
import io.github.namanwtf.kaon.updater.ErrorKind
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.HttpResponse
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.SpeechPackSource
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executor
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Voice packs" (docs/VOICE.md): the catalog compiled into the app, the download of a pack (the engine, the voice detector and
 * the pack, each checked against its pin, the .gz files unpacked), the per-language choice, the switch whose off is exactly
 * 0.1.38, and a phone updated from 0.1.38 with its speech models, which keeps using them with nothing fetched. No network.
 */
class VoicePacksTest {

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    private val engine = ByteArray(9_000) { (it % 13).toByte() }
    private val vad = ByteArray(7_000) { (it % 17).toByte() }
    private val pack = ByteArray(20_000) { (it % 251).toByte() }
    private val vadGz = gz(vad)
    private val packGz = gz(pack)
    /** The session's voice detector, as voice-models-1 serves it (its exact size). */
    private val detector = ByteArray(SpeechPacks.DETECTOR_BYTES.toInt()) { (it % 7).toByte() }
    private val served = mapOf(
        "libkaontinyasr-arm64-v8a.so" to engine,
        "silero_vad.onnx.gz" to vadGz,
        "hi-mr-ur.tzf.gz" to packGz,
        VoiceModels.VAD_FILE to detector,
    )
    private val catalogText = """
        # a test catalog
        release	speech-packs-1
        engine	arm64-v8a	libkaontinyasr-arm64-v8a.so	${sha(engine)}	${engine.size}	0
        vad	-	silero_vad.onnx.gz	${sha(vadGz)}	${vadGz.size}	${vad.size}
        pack	hi-mr-ur	hi-mr-ur.tzf.gz	${sha(packGz)}	${packGz.size}	${pack.size}
        lang	hi	hi-mr-ur	hi
        lang	hinglish	hi-mr-ur	hi
    """.trimIndent()
    private val catalog = SpeechPackCatalog.parse(catalogText)

    private val root: File = Files.createTempDirectory("voice").toFile()
    private val packs = SpeechPacks(File(root, SpeechPacks.FOLDER), { catalog }, arrayOf("arm64-v8a"), detectorPin = sha(detector))

    private var status = 200
    private val asked = ArrayList<String>()
    private val http = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            asked += url
            val body = served.getValue(url.substringAfterLast('/'))
            return object : HttpResponse {
                override val status = this@VoicePacksTest.status
                override val contentLength = body.size.toLong()
                override fun header(name: String): String? = null
                override val body: InputStream get() = ByteArrayInputStream(body)
                override fun close() {}
            }
        }
    }
    private val queue = ArrayList<Runnable>()
    private fun runBackground() { while (queue.isNotEmpty()) queue.removeAt(0).run() }

    private fun controller(id: String = "hi-mr-ur") = SpeechModelController(
        models = VoiceModels(root),
        downloader = {
            val files = SpeechPackController.files(packs, id, catalog)
            packs.adoptDetector(VoiceModels(root, vadPin = sha(detector)))
            ModelDownloader(Fetcher(http), packs.dir, files, url = { SpeechPackController.url(catalog, it) }, freeBytes = { Long.MAX_VALUE })
        },
        background = Executor { queue += it },
        onMain = { it() },
        ready = { packs.ready(id, catalog) },
        bytes = { packs.bytesOnDisk(id, catalog) },
        delete = { packs.remove(id, catalog) },
    )

    @Test
    fun theAppsCatalogNamesItsOwnReleaseAndServesEveryAbiAndLanguageItNames() {
        val c = SpeechPackCatalog.parse(File(repoRoot(), "app/src/main/assets/voice/speechpacks.tsv").readText())
        assertTrue(c.offered, "the catalog compiled into the app parses")
        assertTrue(SpeechPackSource.TAG.matches(c.tag))
        assertEquals(VOICE_ABIS, c.engines.keys, "an engine for every ABI voice typing runs on")
        assertTrue(c.languages.isNotEmpty())
        for ((lang, route) in c.languages) assertTrue(route.pack == SpeechPackCatalog.WHISPER || route.pack in c.packs, "$lang's pack ${route.pack} is pinned")
        assertNotNull(c.route("en", null), "English")
        assertNotNull(c.route("hi", null), "Hindi")
        assertEquals(c.route("hi", null), c.route("en", SpeechPackCatalog.HINGLISH), "Hinglish is Hindi's pack, asked for Hindi")
        assertNull(c.route("auto", null), "TinyASR hears one language at a time: detecting the language stays Whisper's")
        assertNull(c.route("cy", null), "a language without a pack stays on Whisper")
        // the voice detector and every pack are gzip files that unpack to a known size; the engines are kept as downloaded
        assertTrue(c.vad!!.unpackedBytes > 0 && c.packs.values.all { it.unpackedBytes > 0 })
        assertTrue(c.engines.values.all { it.unpackedBytes == 0L && it.name == "libkaontinyasr-${c.engines.entries.first { e -> e.value == it }.key}.so" })
    }

    @Test
    fun aMalformedCatalogOffersNothingRatherThanHalf() {
        assertFalse(SpeechPackCatalog.parse(catalogText.replace("speech-packs-1", "voice-models-3")).offered)
        assertFalse(SpeechPackCatalog.parse(catalogText.replace(sha(engine), "abc")).offered)
        assertFalse(SpeechPackCatalog.parse(catalogText + "\nsomething\telse").offered)
        assertFalse(SpeechPackCatalog.parse(catalogText.replace("\t${pack.size}", "\t0")).offered, "a .gz file needs its unpacked size")
        assertFalse(SpeechPackCatalog.parse("").offered)
        assertTrue(catalog.offered)
    }

    @Test
    fun aTapDownloadsTheEngineTheDetectorAndThePackAndEachIsChecked() {
        val c = controller()
        assertEquals(SpeechModelState.Missing, c.state)
        assertFalse(packs.ready("hi-mr-ur"))
        c.download()
        assertTrue(asked.isEmpty(), "nothing is asked before the background thread runs")
        runBackground()
        assertIs<SpeechModelState.Ready>(c.state)
        assertEquals(
            listOf("speech-packs-1/libkaontinyasr-arm64-v8a.so", "speech-packs-1/silero_vad.onnx.gz", "voice-models-1/ggml-silero-v6.2.0.bin", "speech-packs-1/hi-mr-ur.tzf.gz").map {
                "https://github.com/namanwtf/kaon/releases/download/$it"
            },
            asked,
            "the session's voice detector is the speech model's own file, from its published release",
        )
        assertTrue(packs.detectorReady())
        assertTrue(packs.ready("hi-mr-ur"))
        assertTrue(File(packs.dir, "hi-mr-ur.tzf").readBytes().contentEquals(pack), "unpacked")
        assertTrue(File(packs.dir, "silero_vad.onnx").readBytes().contentEquals(vad))
        assertFalse(File(packs.dir, "hi-mr-ur.tzf.gz").exists(), "the compressed download is not kept")
        assertEquals(listOf("hi-mr-ur"), packs.readyPacks())
        // a file changed on the phone (another size) is not the verified file any more
        File(packs.dir, "hi-mr-ur.tzf").appendBytes(byteArrayOf(1))
        assertFalse(packs.ready("hi-mr-ur"))
        c.remove()
        runBackground()
        assertEquals(SpeechModelState.Missing, c.state)
        assertFalse(packs.dir.exists(), "the last pack takes the engine and the detector along")
    }

    @Test
    fun anUnpublishedReleaseIsAFailureTheCardSaysIsNotAvailableYet() {
        status = 404
        val c = controller()
        c.download()
        runBackground()
        val failed = assertIs<SpeechModelState.Failed>(c.state)
        assertEquals(ErrorKind.HTTP, failed.error.kind)
        assertEquals("404", failed.error.detail)
        assertEquals(1, asked.size, "asked once, on the tap; never again by itself")
    }

    @Test
    fun onlyItsOwnReleasesAreEverPutIntoALink() {
        assertEquals("https://github.com/namanwtf/kaon/releases/download/speech-packs-1/x", SpeechPackSource.url("speech-packs-1", "x"))
        assertFailsWith<IllegalArgumentException> { SpeechPackSource.url("voice-models-2", "x") }
        assertFailsWith<IllegalArgumentException> { SpeechPackSource.url("speech-packs-1/../x", "x") }
    }

    /** A pack works without the speech model: removing the speech model leaves it, and its room is its own row's. */
    @Test
    fun removingTheSpeechModelKeepsThePacksAndEachHasItsOwnRoom() {
        File(root, VoiceModels.SPEECH_FILE).writeBytes(engine)
        File(root, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).writeText(sha(engine))
        val models = VoiceModels(root, speechPin = sha(engine))
        val c = controller()
        c.download()
        runBackground()
        val base = models.bytesOnDisk()
        assertTrue(base < pack.size, "the speech model's row does not count the packs")
        assertEquals(packs.bytesOnDisk("hi-mr-ur"), (c.state as SpeechModelState.Ready).bytes)
        assertTrue(packs.bytesOnDisk("hi-mr-ur") >= pack.size + vad.size + engine.size + detector.size, "the only pack's row counts the shared files")
        assertTrue(models.remove())
        assertFalse(models.speechReady)
        assertTrue(packs.ready("hi-mr-ur"), "the pack stays")
        assertEquals(listOf("hi-mr-ur"), packs.onPhone())
        assertTrue(packs.serves("hi", null, "hi-IN", whisperDetects = false), "and serves its language alone")
    }

    /** What's downloaded: a row per pack on the phone, its own Delete, beside (not inside) the speech model's row. */
    @Test
    fun whatsDownloadedHasARowPerPack() {
        val c = controller()
        c.download()
        runBackground()
        val speech = object : io.github.namanwtf.kaon.ui.state.SpeechModelHost {
            override val state: SpeechModelState = SpeechModelState.Ready(60_000_000)
            override fun download() {}
            override fun cancel() {}
            override fun remove() { error("the speech model's row is not the pack's") }
            override fun dismiss() {}
            override fun refresh() {}
        }
        val list = DownloadsList(
            io.github.namanwtf.kaon.ui.state.NoLanguagePacks, io.github.namanwtf.kaon.ui.state.NoTranslation, speech,
            voicePacks = { packs.onPhone().map { Triple(it, listOf("hi", SpeechPackCatalog.HINGLISH), c as io.github.namanwtf.kaon.ui.state.SpeechModelHost) } },
            voicePacksRelease = catalog.tag,
        )
        list.refresh()
        val rows = list.items
        assertEquals(2, rows.size)
        val row = assertIs<io.github.namanwtf.kaon.ui.state.DownloadItem.VoicePack>(rows[1])
        assertEquals("hi-mr-ur", row.pack)
        assertEquals("speech-packs-1", row.release)
        assertEquals(packs.bytesOnDisk("hi-mr-ur"), row.bytes)
        list.remove(row)
        runBackground()
        assertFalse(packs.dir.exists(), "the last pack goes with the engine and the detectors")
        list.refresh()
        assertEquals(1, list.items.size, "the speech model's row stays")
    }

    /** The speech model's verified voice detector is linked, not fetched again; removing either folder leaves the other's. */
    @Test
    fun aPhoneWithTheSpeechModelGetsThePacksDetectorWithoutAFetch() {
        File(root, VoiceModels.VAD_FILE).writeBytes(detector)
        File(root, VoiceModels.VAD_FILE + VoiceModels.NOTE_SUFFIX).writeText(sha(detector))
        val c = controller()
        c.download()
        runBackground()
        assertIs<SpeechModelState.Ready>(c.state)
        assertFalse(asked.any { it.endsWith(VoiceModels.VAD_FILE) }, "linked from the speech model's folder")
        assertTrue(packs.detectorReady())
        assertTrue(VoiceModels(root, vadPin = sha(detector)).remove())
        assertTrue(packs.detectorReady(), "the pack keeps its detector when the speech model goes")
        c.remove()
        runBackground()
        assertFalse(packs.dir.exists())
    }

    /**
     * "Detect the language": Whisper's while the speech model is on the phone (nothing changes); with only packs, the pack of the
     * layout's language, nothing asked. A layout without a pack is not served by a pack (the setup screen then offers the speech
     * model for it).
     */
    @Test
    fun detectingTheLanguageWithOnlyPacksUsesTheLayoutsPack() {
        controller().download()
        runBackground()
        assertTrue(packs.serves("auto", null, "hi-IN", whisperDetects = false))
        assertFalse(packs.serves("auto", null, "hi-IN", whisperDetects = true), "with the speech model, detecting stays Whisper's")
        assertFalse(packs.serves("auto", null, "cy-GB", whisperDetects = false))
        assertFalse(packs.serves("auto", null, null, whisperDetects = false))
        assertEquals("hi", packs.routeFor("auto", null, "hi-IN", whisperDetects = false)?.code)
        assertNull(KeyboardVoiceEngine.packLoader(packs, { true }) { true }.load(DictationOptions(language = "auto", locale = "hi-IN")))
    }

    /** The tap: a verified pack for the layout's language is enough, read again on the disk when the last read said no. */
    @Test
    fun aTapIsReadyWithOnlyThePackOfItsLanguage() {
        val readiness = io.github.namanwtf.kaon.dictation.PackReadiness(packs) { it.run() }
        readiness.refresh()
        assertFalse(readiness.servesForTap(SpokenLanguage("hi", null, "hi-IN")))
        controller().download()
        runBackground()
        assertTrue(readiness.servesForTap(SpokenLanguage("hi", null, "hi-IN")), "seen on the next tap")
        assertTrue(readiness.servesForTap(SpokenLanguage("hi", SpeechPackCatalog.HINGLISH, "hi-Latn-IN")))
        assertFalse(readiness.servesForTap(SpokenLanguage("cy", null, "cy-GB")))
        assertTrue(
            io.github.namanwtf.kaon.dictation.chooseVoiceRoute(modelReady = true, engineAllowed = true, addonChosen = true) {
                io.github.namanwtf.kaon.voiceclient.VoiceClient.Availability.AVAILABLE
            } == io.github.namanwtf.kaon.dictation.VoiceRoute.BUILT_IN,
            "the built-in engine, not the add-on, once a pack serves the language",
        )
    }

    /** Off: the switch is read and nothing else; the catalog is never opened, no file is looked at, Whisper loads as in 0.1.38. */
    @Test
    fun offIsExactly0138() {
        val untouched = SpeechPacks(File(root, SpeechPacks.FOLDER), { error("the catalog is read") }, arrayOf("arm64-v8a"))
        val loader = KeyboardVoiceEngine.packLoader(untouched, { false }) { error("the speech model is looked at") }
        assertFalse(loader.detectorReady(), "the packs' voice detector is never used while off")
        for (lang in listOf("hi", "en", "auto")) assertNull(loader.load(DictationOptions(language = lang)))
        assertNull(loader.load(DictationOptions(language = "en", textLanguage = SpeechPackCatalog.HINGLISH)))
        // and the engine then loads exactly what it loaded before: the base model, or the more accurate one
        assertNull(BuiltInEngine.loadWithPack(null, DictationOptions(language = "hi")))
        assertNull(BuiltInEngine.loadWithPack({ error("a pack that fails") }, DictationOptions(language = "hi")), "a failure is Whisper's turn")
        assertFalse(File(root, SpeechPacks.FOLDER).exists())
    }

    /**
     * A phone updated from 0.1.38 has the base model (and maybe the more accurate one) and no pack: the switch is on, and every
     * dictation still loads its Whisper model; nothing is downloaded or created, a pack comes only from a tap in Settings.
     */
    @Test
    fun aPhoneWithItsSpeechModelsKeepsUsingThemWithNothingFetched() {
        File(root, VoiceModels.SPEECH_FILE).writeBytes(engine)
        File(root, VoiceModels.SPEECH_FILE + VoiceModels.NOTE_SUFFIX).writeText(sha(engine))
        val models = VoiceModels(root, speechPin = sha(engine))
        assertTrue(models.speechReady)
        val loader = KeyboardVoiceEngine.packLoader(packs, { true }) { models.speechReady }
        for (lang in listOf("hi", "en", "cy", "auto")) assertNull(loader.load(DictationOptions(language = lang)), lang)
        assertEquals(VoiceModels.SPEECH_FILE, BuiltInEngine.loadSpeech(models, models.speech, { false }) { it.name })
        assertTrue(asked.isEmpty(), "nothing fetched")
        assertFalse(packs.dir.exists(), "nothing created")
        assertTrue(packs.readyPacks().isEmpty())
    }

    @Test
    fun theScreenOffersAPackForEachOfTheUsersLanguagesThatHasOne() {
        val locales = mapOf("hi_inscript" to "hi-IN", "hi_latn_qwerty" to "hi-Latn-IN", "nb_qwerty" to "nb-NO")
        val spoken = VoicePacks.languagesOf(listOf("hi_inscript", "hi_latn_qwerty", "en_qwerty", "en_dvorak", "nb_qwerty", "cy_qwerty", "numeric")) { locales[it] }
        assertEquals(listOf("hi", "hi", "en", "no", "cy"), spoken.map { it.language })
        assertEquals(listOf(null, SpeechPackCatalog.HINGLISH, null, null, null), spoken.map { it.textLanguage })
        assertEquals(listOf("hi-IN", "hi-Latn-IN", null, "nb-NO", null), spoken.map { it.locale })
        val (offers, whisper) = VoicePacks.plan(spoken, catalog)
        assertEquals(mapOf("hi-mr-ur" to listOf("hi", SpeechPackCatalog.HINGLISH)), offers)
        assertEquals(listOf("en", "no", "cy"), whisper, "this test catalog has only Hindi's pack")
        assertEquals(4, packs.filesFor("hi-mr-ur").size, "the engine, both voice detectors and the pack: it works alone")
        assertTrue(SpeechPacks(packs.dir, { catalog }, arrayOf("mips")).filesFor("hi-mr-ur").isEmpty(), "no engine for this phone: nothing offered")
    }

    @Test
    fun aLayoutsScriptPicksThePacksScript() {
        val c = SpeechPackCatalog.parse(catalogText.replace("lang\thi\thi-mr-ur\thi", listOf(
            "lang\thi\thi-mr-ur\thi", "lang\tzh\thi-mr-ur\tzh-Hans", "lang\tzh-TW\thi-mr-ur\tzh-Hant",
            "lang\tsr\thi-mr-ur\tsr", "lang\tsr-Latn\thi-mr-ur\tsr_latn", "lang\tno\thi-mr-ur\tno-Bokmål",
            "lang\tzh-HK\t-\t-",
        ).joinToString("\n")))
        assertTrue(c.offered)
        assertEquals(listOf("sr-Latn-RS", "sr-Latn", "sr"), SpeechPackCatalog.keysFor("sr", "sr-Latn-RS"))
        assertEquals(listOf("no-NO", "no"), SpeechPackCatalog.keysFor("no", "nb_no"))
        assertEquals(listOf("en"), SpeechPackCatalog.keysFor("en", "de-DE"), "a locale of another language adds nothing")
        assertEquals(emptyList(), SpeechPackCatalog.keysFor("auto", "sr-Latn-RS"))
        assertEquals("sr_latn", c.route("sr", null, "sr-Latn-RS")?.code, "Serbian on the Latin layout: TinyASR's Latin Serbian")
        assertEquals("sr", c.route("sr", null, "sr-RS")?.code, "on the Cyrillic layout: Cyrillic")
        assertEquals("sr", c.route("sr", null)?.code)
        assertEquals("zh-Hant", c.route("zh", null, "zh-TW")?.code, "Traditional characters on the Traditional layout")
        assertEquals("zh-Hans", c.route("zh", null, "zh-CN")?.code)
        assertNull(c.route("zh", null, "zh-HK"), "a line of \"-\" keeps its script on Whisper, before the language's line")
        assertEquals(null to listOf("zh"), VoicePacks.plan(listOf(SpokenLanguage("zh", null, "zh-HK")), c).let { it.first["hi-mr-ur"] to it.second })
        assertEquals("no-Bokmål", c.route("no", null, "nb-NO")?.code)
        assertEquals("hi", c.route("hi", SpeechPackCatalog.HINGLISH, "hi-Latn-IN")?.code, "Hinglish: Hindi's pack, whatever the locale")
        assertNull(c.route("auto", null, "zh-TW"))
        val (offers, _) = VoicePacks.plan(listOf(
            SpokenLanguage("zh", null, "zh-TW"), SpokenLanguage("zh", null, "zh-CN"), SpokenLanguage("sr", null, "sr-Latn-RS"),
            SpokenLanguage("sr", null, "sr-RS"),
        ), c)
        assertEquals(mapOf("hi-mr-ur" to listOf("zh-TW", "zh", "sr-Latn", "sr")), offers, "the screen names each script once")
    }

    private fun repoRoot(): File {
        var d: File? = File("").absoluteFile
        while (d != null && !File(d, "settings.gradle.kts").isFile) d = d.parentFile
        return d ?: error("repository root not found")
    }
}
