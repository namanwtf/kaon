package io.github.namanwtf.kaon.updates

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.namanwtf.kaon.dictation.SpeechPackCatalog
import io.github.namanwtf.kaon.dictation.SpeechPacks
import io.github.namanwtf.kaon.dictation.VoiceModels
import io.github.namanwtf.kaon.updater.Fetcher
import io.github.namanwtf.kaon.updater.ModelDownloader
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.SpeechPackSource
import io.github.namanwtf.kaon.ui.state.ReleaseFile
import io.github.namanwtf.kaon.ui.state.VoicePackOffer
import io.github.namanwtf.kaon.ui.state.VoicePacks
import io.github.namanwtf.kaon.ui.state.layoutLocaleOf
import java.io.File
import java.util.concurrent.Executors

/**
 * The downloads of the voice packs (Settings, Voice typing, "Voice packs"; docs/VOICE.md): one [SpeechModelController] per pack,
 * the same steps on a tap as the speech model's, into the packs' own folder ([SpeechPacks.dir]), from the release the catalog
 * names. A pack's download brings the speech engine for this phone's ABI, TinyASR's voice detector and the session's voice
 * detector with it the first time (later packs find them in place), so that a pack works without the speech model. That last
 * file is the speech model's own (voice-models-1, already published): linked from the speech model's folder when it is on the
 * phone, else fetched from that release. Until the packs' release is published the tap's download answers HTTP 404, and the
 * card says the pack is not available yet. The offline edition imports the same files from the files the user picked ([Transport]), checked
 * against the same pins. The keyboard needs no word of it: each dictation looks whether a verified pack serves its language.
 */
object SpeechPackController {
    private val instances = HashMap<String, SpeechModelController>()
    private val background by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "kaon-voice-packs").apply { isDaemon = true } } }

    /** The pinned files of [pack] as the downloader takes them (the engine, the voice detector, the pack); empty: none here. */
    fun files(packs: SpeechPacks, pack: String, catalog: SpeechPackCatalog): List<ModelFile> =
        packs.filesFor(pack, catalog).map { f ->
            if (f.unpackedBytes > 0) {
                ModelFile(f.name, f.sha256, approxBytes = f.bytes, maxBytes = f.bytes, unpackTo = f.localName,
                    maxUnpackedBytes = f.unpackedBytes, exactBytes = f.unpackedBytes)
            } else {
                ModelFile(f.name, f.sha256, approxBytes = f.bytes, maxBytes = f.bytes, exactBytes = f.bytes)
            }
        }

    /** The download of [pack], one per process (created by the screen that shows it, never by the keyboard service). */
    @Synchronized
    fun get(context: Context, pack: String): SpeechModelController = instances.getOrPut(pack) {
        val app = context.applicationContext
        val catalog = SpeechPackCatalog.of(app)
        val packs = SpeechPacks(app)
        SpeechModelController(
            models = VoiceModels(app),
            downloader = {
                val files = files(packs, pack, catalog)
                // the edition's transport: GitHub in the standard edition, the files the user picked in the offline edition
                packs.adoptDetector(VoiceModels(app))
                ModelDownloader(Fetcher(Transport.forFiles(files)), packs.dir, files, url = { url(catalog, it) })
            },
            background = background,
            onMain = mainThread(),
            // the engine is native code: nobody may write it once it is verified (the keyboard checks that again before loading it)
            onReady = {
                packs.engine(catalog)?.let { File(packs.dir, it.localName).setReadOnly() }
                io.github.namanwtf.kaon.dictation.PackReadiness.changed()
            },
            onRemoved = { io.github.namanwtf.kaon.dictation.PackReadiness.changed() },
            ready = { packs.ready(pack, catalog) },
            bytes = { packs.bytesOnDisk(pack, catalog) },
            delete = { packs.remove(pack, catalog) },
        )
    }

    /**
     * The packs for the user's [layouts] ("Voice packs" in Settings, and the setup screen): one offer per pack that serves one of
     * them and has an engine for this phone, and the languages that stay on the speech model (no pack, or none for this phone).
     * Reads the catalog and the layouts' `locale:` lines (small assets) and creates the packs' download controllers.
     */
    fun offers(context: Context, layouts: List<String>): VoicePacks {
        val app = context.applicationContext
        val catalog = SpeechPackCatalog.of(app)
        if (!catalog.offered) return VoicePacks.NONE
        val packs = SpeechPacks(app)
        val (served, whisper) = VoicePacks.plan(VoicePacks.languagesOf(layouts) { layoutLocaleOf(app, it) }, catalog)
        val offers = ArrayList<VoicePackOffer>()
        val unserved = ArrayList(whisper)
        for ((pack, langs) in served) {
            val files = packs.filesFor(pack, catalog)
            if (files.isEmpty()) { unserved += langs; continue }
            offers += VoicePackOffer(
                pack = pack,
                languages = langs,
                megabytes = megabytes(files.sumOf { it.localBytes }),
                files = files.map { ReleaseFile(it.name, release(catalog, it.name)) },
                host = get(app, pack),
                ownMegabytes = megabytes(catalog.packs.getValue(pack).localBytes),
                sharedWithModelMegabytes = megabytes(packs.detectorFile().localBytes),
            )
        }
        return VoicePacks(offers, unserved)
    }

    private fun megabytes(bytes: Long): Int = ((bytes + (1 shl 19)) shr 20).toInt()

    /** Where a file of a pack comes from: the session's voice detector from the speech model's release, the rest from the packs'. */
    fun url(catalog: SpeechPackCatalog, name: String): String =
        if (name == io.github.namanwtf.kaon.updater.VoiceModelSource.VAD) io.github.namanwtf.kaon.updater.VoiceModelSource.url(name)
        else SpeechPackSource.url(catalog.tag, name)

    /** The release a pack's file is an asset of (as the offline edition names it). */
    fun release(catalog: SpeechPackCatalog, name: String): String =
        if (name == io.github.namanwtf.kaon.updater.VoiceModelSource.VAD) io.github.namanwtf.kaon.updater.VoiceModelSource.TAG else catalog.tag

    private fun mainThread(): (() -> Unit) -> Unit {
        val main = Handler(Looper.getMainLooper())
        return { block -> if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }
    }
}
