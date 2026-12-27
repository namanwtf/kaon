package io.github.namanwtf.kaon.updates

import android.content.Context
import io.github.namanwtf.kaon.ui.state.DownloadItem
import io.github.namanwtf.kaon.ui.state.DownloadsHost
import io.github.namanwtf.kaon.ui.state.LanguageModelState
import io.github.namanwtf.kaon.ui.state.LanguagePacksHost
import io.github.namanwtf.kaon.ui.state.NoLanguagePacks
import io.github.namanwtf.kaon.ui.state.PackState
import io.github.namanwtf.kaon.ui.state.SpeechModelHost
import io.github.namanwtf.kaon.ui.state.SpeechModelState
import io.github.namanwtf.kaon.ui.state.TranslationHost
import io.github.namanwtf.kaon.ui.state.NoWritingHelp
import io.github.namanwtf.kaon.ui.state.WritingHelpHost
import io.github.namanwtf.kaon.ui.state.WritingHelpState

/**
 * Everything Kaon downloaded and keeps (Settings, Updates, "What's downloaded"; docs/UPDATES.md): the language packs, the
 * translation languages and engine, voice typing's speech model, the "Better suggestions" models, the "Emoji in your languages"
 * lists, writing help and the sticker pack, read from the controllers that downloaded them (their
 * Compose state, so the list follows a download or a deletion made elsewhere). Delete goes to the same controllers. Nothing
 * here goes online.
 */
class DownloadsList(
    private val packs: LanguagePacksHost,
    private val translation: TranslationHost,
    private val speech: SpeechModelHost?,
    /** The "Better suggestions" models (docs/PREDICTION_PACKS.md); none in tests that do not ask. */
    private val predictions: LanguagePacksHost = NoLanguagePacks,
    /** Writing help's download (docs/WRITING_HELP.md); none in tests that do not ask. */
    private val writing: WritingHelpHost = NoWritingHelp,
    /** The "Emoji in your languages" lists (docs/EMOJI.md); none in tests that do not ask. */
    private val emoji: LanguagePacksHost = NoLanguagePacks,
    /** The sticker pack (docs/STICKERS.md); none in tests that do not ask. */
    private val stickers: io.github.namanwtf.kaon.ui.state.StickersHost = io.github.namanwtf.kaon.ui.state.NoStickers,
    private val stickersRelease: String = "",
    /** "Kaon in <language>" (docs/TRANSLATIONS.md); none in tests that do not ask. */
    private val translations: LanguagePacksHost = NoLanguagePacks,
) : DownloadsHost {

    constructor(context: Context, speech: SpeechModelHost?) :
        this(
            LanguagePacksController.get(context), TranslationModelsController.get(context), speech, LanguagePacksController.predictions(context),
            WritingHelpController.get(context), LanguagePacksController.emoji(context), StickersController.get(context),
            StickersController.pins(context)?.release.orEmpty(), LanguagePacksController.ui(context),
        )

    override val items: List<DownloadItem>
        get() {
            val out = ArrayList<DownloadItem>()
            for (p in packs.packs) {
                val s = p.state
                if (s is PackState.Ready) out += DownloadItem.Pack(p.id, p.kinds - s.missing.toSet(), s.bytes, packs.release)
            }
            val engine = translation.engine?.takeIf { it.onPhone }
            // the languages whose models are on the phone: those that translate, and those waiting for the engine (deleted,
            // not published yet, or another one pinned by an update), which take room all the same
            val withModels = translation.languages.filter { it.state is LanguageModelState.Ready || (it.modelsOnPhone && it.state !is LanguageModelState.Downloading) }
            for (l in withModels) {
                val ready = l.state as? LanguageModelState.Ready
                // the last language goes with the engine (TranslationModelsController.remove): the dialog says so; not while
                // another translation download runs (the controller then keeps the engine)
                val last = withModels.size == 1 && engine != null && !translation.busy
                out += DownloadItem.Translation(
                    l.code, l.files, ready?.bytes ?: l.modelsBytes, translation.release,
                    needsEngine = ready == null, engineGoesToo = if (last) engine!!.diskBytes else 0L,
                )
            }
            engine?.let { out += DownloadItem.Engine(it.abi, it.diskBytes, it.release) }
            (speech?.state as? SpeechModelState.Ready)?.let { out += DownloadItem.Speech(it.bytes) }
            for (p in predictions.packs) {
                val s = p.state
                if (s is PackState.Ready) out += DownloadItem.Prediction(p.id, s.bytes, predictions.release)
            }
            for (p in emoji.packs) {
                val s = p.state
                if (s is PackState.Ready) out += DownloadItem.Prediction(p.id, s.bytes, emoji.release, emoji = true)
            }
            (writing.state as? WritingHelpState.Ready)?.let { out += DownloadItem.Writing(it.bytes, io.github.namanwtf.kaon.writing.WritingCatalog.BUILT_IN.release) }
            (stickers.state as? WritingHelpState.Ready)?.let { out += DownloadItem.Stickers(it.bytes, stickersRelease) }
            for (p in translations.packs) {
                val s = p.state
                if (s is PackState.Ready) out += DownloadItem.Translated(p.layouts.firstOrNull() ?: p.id, s.bytes, translations.release, p.id)
            }
            return out
        }

    override fun remove(item: DownloadItem) {
        when (item) {
            is DownloadItem.Pack -> packs.remove(item.id)
            is DownloadItem.Translation -> translation.remove(item.code)
            is DownloadItem.Engine -> translation.removeEngine()
            is DownloadItem.Speech -> speech?.remove()
            is DownloadItem.Prediction -> (if (item.emoji) emoji else predictions).remove(item.id)
            is DownloadItem.Writing -> writing.remove()
            is DownloadItem.Stickers -> stickers.remove()
            is DownloadItem.Translated -> translations.remove(item.id)
        }
    }

    override fun refresh() {
        packs.refresh()
        translation.refresh()
        speech?.refresh()
        predictions.refresh()
        emoji.refresh()
        writing.refresh()
        stickers.refresh()
        translations.refresh()
    }
}
