package io.github.namanwtf.kaon.ui.state

import io.github.namanwtf.kaon.updater.UpdateError

/** Where one translation language (both directions with English) is: not on the phone, downloading, on it, or what went wrong. */
sealed interface LanguageModelState {
    data object Missing : LanguageModelState

    /** Downloading: bytes so far of about [total]; [file] is the file being fetched now (its name in the release). */
    data class Downloading(val done: Long, val total: Long, val file: String? = null) : LanguageModelState {
        val percent: Int get() = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
    }

    /** On the phone and verified; [bytes] is the room it takes. */
    data class Ready(val bytes: Long) : LanguageModelState

    /** The last download stopped: [error] says why (what was downloaded is kept, so Download again continues it). */
    data class Failed(val error: UpdateError) : LanguageModelState

    /**
     * The files are not published yet: the release answered "not found" (HTTP 404) for the language's first file, before any
     * of it arrived. Nothing was downloaded and nothing is tried again by itself; Download can be tapped again later.
     */
    data object NotPublished : LanguageModelState

    /**
     * The language's models are on the phone, but the engine's release is not published yet (HTTP 404 for the engine, asked for
     * after the models). Nothing is tried again by itself; the models stay, and Delete removes them.
     */
    data object EngineNotPublished : LanguageModelState
}

/**
 * A row of Settings, Translation: the language, what it costs, and where it is. [files] is how many model files the language
 * is (both directions: model, vocabulary and word list each); [modelsOnPhone]: they are all on the phone already, taking
 * [modelsBytes] (only the engine is missing: deleted, not published yet, or another engine pinned by an update), so a
 * download fetches the engine only, and Delete removes the models.
 */
data class TranslationLanguage(
    val code: String,
    val downloadBytes: Long,
    val diskBytes: Long,
    val state: LanguageModelState,
    val files: Int = 6,
    val modelsOnPhone: Boolean = false,
    val modelsBytes: Long = 0L,
    /** Its model files as assets of Kaon's release: what the offline edition says to fetch and import. */
    val releaseFiles: List<ReleaseFile> = emptyList(),
    /**
     * A language of the first release (translate-models-1): the older engine of 0.1.37 runs it, so with that engine on the
     * phone its download brings no engine. The others bring the pinned engine ([TranslationEngineInfo.older]).
     */
    val runsOnOlderEngine: Boolean = true,
)

/**
 * The translation engine of this phone (docs/TRANSLATE.md, "The engine is a download"): `libkaontranslate-<abi>.so`, [bytes]
 * long, downloaded together with the first language. [onPhone]: it is there and verified; [diskBytes] what it takes.
 */
data class TranslationEngineInfo(
    val abi: String,
    val name: String,
    val bytes: Long,
    val onPhone: Boolean,
    val diskBytes: Long,
    /** The release it comes from (engine.tsv's release line, `translate-engine-N`). */
    val release: String = "",
    /**
     * The engine on the phone is an older one (translate-engine-1, kept from 0.1.37): it translates the languages it did then,
     * one model at a time, and this engine is offered as an update ([TranslationHost.updateEngine]), never fetched by itself.
     */
    val older: Boolean = false,
    /** The older engine's release a first-release language may bring instead while [release] is not there (offline: import). */
    val olderRelease: String? = null,
    /** Where the update to this engine is: Missing (none running), Downloading, NotPublished or Failed. */
    val update: LanguageModelState = LanguageModelState.Missing,
) {
    /** This engine comes with [lang]'s download: none is on the phone, or the older one, which does not run [lang]. */
    fun comesWith(lang: TranslationLanguage): Boolean = !onPhone || (older && !lang.runsOnOlderEngine)
}

/**
 * What Settings, Translation needs from the model downloads (docs/TRANSLATE.md). Everything happens on a tap; nothing here
 * runs in the keyboard service, which only looks which languages are on the phone.
 */
interface TranslationHost {
    /** This phone can run the engine (Android 9 or later, 64-bit ARM or x86-64). */
    val supported: Boolean

    /** Every language of the catalog, in its order. Backed by Compose state. */
    val languages: List<TranslationLanguage>

    /** The engine of this phone's ABI; null where translation is not [supported]. Backed by Compose state. */
    val engine: TranslationEngineInfo? get() = null

    /** The release the models come from (models.tsv's release line, `translate-models-N`). */
    val release: String get() = io.github.namanwtf.kaon.translate.ModelCatalog.BUILT_IN.release

    /** A download is under way (one at a time): a language's, or the engine's update. */
    val busy: Boolean get() = languages.any { it.state is LanguageModelState.Downloading } || engine?.update is LanguageModelState.Downloading

    /**
     * Downloads both directions of [code] from Kaon's GitHub release, verified against the pins in the app, then the engine
     * when it is not on the phone (last: when the models' release is not there, nothing at all is fetched).
     */
    fun download(code: String)

    /** Deletes the engine (the languages stay; translating needs the engine downloaded again). */
    fun removeEngine() {}

    /**
     * Replaces the older engine on the phone with this build's (on a tap only): faster language switching. [cancel] stops it,
     * [dismiss] with `"engine"` clears what it said.
     */
    fun updateEngine() {}

    /** Stops the running download and deletes what it had downloaded. */
    fun cancel()

    /** Deletes [code] from the phone. */
    fun remove(code: String)

    /** Clears an error (or the note that downloads are not published yet). */
    fun dismiss(code: String)

    /** Looks at the files again (when the screen comes back). */
    fun refresh()

    companion object {
        /** What [dismiss] takes for the engine's update ([updateEngine]): no language has this code. */
        const val ENGINE = "engine"
    }
}

/** A stand-in for previews and tests: nothing on the phone, nothing happens. */
object NoTranslation : TranslationHost {
    override val supported: Boolean = true
    override val languages: List<TranslationLanguage> =
        io.github.namanwtf.kaon.translate.ModelCatalog.BUILT_IN.languages.map { TranslationLanguage(it.code, it.downloadBytes, it.diskBytes, LanguageModelState.Missing) }
    override fun download(code: String) {}
    override fun cancel() {}
    override fun remove(code: String) {}
    override fun dismiss(code: String) {}
    override fun refresh() {}
}
