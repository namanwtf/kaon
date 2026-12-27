package io.github.namanwtf.kaon.langpacks

import android.content.Context
import android.content.res.AssetManager
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.ime.AssetDictionarySource
import io.github.namanwtf.kaon.ime.DictionarySource
import io.github.namanwtf.kaon.keyboard.emoji.AssetEmojiSource
import io.github.namanwtf.kaon.keyboard.emoji.EmojiSource
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

/**
 * The language packs on the phone (docs/MULTILANGUAGE.md, "Language packs"): the data of the languages added after 0.1.30,
 * downloaded on a tap in Settings, Languages, into `no_backup/langpacks/` (credential-encrypted, private to Kaon, left out of
 * Android's backup). Nothing here goes online: the download is the settings' (`updates/LanguagePacksController`).
 *
 * The keyboard reads a pack's file wherever it read the asset before ([dictionarySource], [emojiSource], [openTranslit]): the
 * APK's own file first (every language of 0.1.30, unchanged), then a verified pack file. Which pack files are there is asked
 * once and kept in memory: for whoever never added a language it is one lookup of a folder that does not exist. A download or
 * a deletion (the settings run in the keyboard's process) calls [changed]: the dictionaries and tables held are dropped, and
 * the next question reads the folder again.
 */
object LanguagePacks {
    const val FOLDER = "langpacks"

    fun folder(context: Context): File = File(AppStorage.noBackupFilesDir(context), FOLDER)

    @Volatile
    private var catalogRead: LanguagePackCatalog? = null

    /** The catalog in the APK (read once, a few KB). */
    fun catalog(context: Context): LanguagePackCatalog = catalogRead ?: synchronized(this) {
        catalogRead ?: context.applicationContext.assets.open(LanguagePackCatalog.ASSET).use { LanguagePackCatalog.parse(it) }
            .also { catalogRead = it }
    }

    fun store(context: Context): LanguagePackStore = LanguagePackStore(folder(context), catalog(context))

    @Volatile
    private var cached: Map<String, File>? = null

    /** Counts [changed] calls: the keyboard compares it at each field start, to drop what it read before a pack came or went. */
    @Volatile
    var version: Int = 0
        private set

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /**
     * The verified pack files by local name. Before the first unlock there are none (the folder is in credential-encrypted
     * storage): a new language's layout types without its data then, as without its pack.
     */
    fun files(context: Context): Map<String, File> {
        cached?.let { return it }
        if (!AppStorage.isUnlocked(context)) return emptyMap()
        val found = runCatching { store(context).verifiedFiles() }.getOrDefault(emptyMap())
        cached = found
        return found
    }

    /**
     * Whether the files of its pack the layout [layoutId] needs are on the phone ([LanguagePack.neededFor]: not the next-word table,
     * which only adds suggestions); true for a layout that needs none.
     */
    fun ready(context: Context, layoutId: String): Boolean {
        val pack = catalog(context).packOf(layoutId) ?: return true
        val have = files(context)
        return pack.neededFor(layoutId).all { it.localName in have }
    }

    /**
     * Bytes a download of [pack] would fetch now: its files not on the phone (a pack of an older release lacks only what a newer
     * one added), without the next-word table while "Next-word suggestions in downloaded languages" is off.
     */
    fun missingBytes(context: Context, pack: LanguagePack): Long {
        val have = files(context)
        val tables = KaonPrefs.from(context.applicationContext).nextWordPackLanguages
        return pack.files.filter { it.localName !in have && (tables || it.kind != PackFileKind.NEXT_WORDS) }.distinctBy { it.localName }.sumOf { it.bytes }
    }

    /** Tells the keyboard's holders of dictionaries and tables to let them go when a pack comes or goes. */
    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    /** A pack was downloaded or deleted in this process: the next question reads the folder again. */
    fun changed() {
        cached = null
        version++
        for (l in listeners) runCatching(l)
    }

    /**
     * The keyboard's dictionaries: the APK's, then the packs' (`<language>.kdic`), with a pack's next-word pairs
     * (`<language>.kdp`) while "Next-word suggestions in the languages of the packs" is on ([KaonPrefs.nextWordPackLanguages]).
     */
    fun dictionarySource(context: Context): DictionarySource {
        val app = context.applicationContext
        return PackDictionarySource(AssetDictionarySource(app.assets), pairs = { KaonPrefs.from(app).nextWordPackLanguages }) { files(app) }
    }

    /**
     * The emoji files: the APK's, then the packs' emoji names (`names_<language>.txt`), then the "Emoji in your languages"
     * downloads' lists and names ([EmojiPacks]).
     */
    fun emojiSource(context: Context, assets: AssetManager): EmojiSource {
        val app = context.applicationContext
        return PackEmojiSource(AssetEmojiSource(assets)) {
            val packs = files(app)
            val emoji = EmojiPacks.files(app)
            if (emoji.isEmpty()) packs else if (packs.isEmpty()) emoji else packs + emoji
        }
    }

    /** A Latin-letters table or rules file (`translit/bn.tsv`): the APK's, else the pack's; null when neither is there. */
    fun openTranslit(context: Context, assets: AssetManager, asset: String): InputStream? {
        try {
            return assets.open(asset)
        } catch (_: IOException) {
            // not in the APK: a pack's file, if it is on the phone
        }
        val file = files(context.applicationContext)[asset.substringAfterLast('/')] ?: return null
        return try {
            FileInputStream(file)
        } catch (_: IOException) {
            null
        }
    }
}

/**
 * [assets] first (the dictionaries of 0.1.30, unchanged), then a pack's verified `<language>.kdic` from [packs], and the pack's
 * next-word pairs `<language>.kdp` when [pairs] says so (never for a dictionary of the APK). Without the pairs file, or with
 * [pairs] false, a pack's dictionary reads exactly as with language-packs-1 (no next-word pairs).
 */
class PackDictionarySource(
    private val assets: DictionarySource,
    private val pairs: () -> Boolean = { true },
    private val packs: () -> Map<String, File>,
) : DictionarySource by assets {
    override fun has(language: String): Boolean = assets.has(language) || "$language$SUFFIX" in packs()

    override fun open(language: String): InputStream =
        if (assets.has(language)) assets.open(language) else FileInputStream(packs()["$language$SUFFIX"] ?: throw IOException("no $language"))

    override fun openPairs(language: String): InputStream? {
        if (assets.has(language) || !pairs()) return null
        val file = packs()["$language$PAIRS"] ?: return null
        return try {
            FileInputStream(file)
        } catch (_: IOException) {
            null
        }
    }

    private companion object {
        const val SUFFIX = ".kdic"
        const val PAIRS = ".kdp"
    }
}

/** [assets] first, then a pack's verified emoji names from [packs]. */
class PackEmojiSource(private val assets: EmojiSource, private val packs: () -> Map<String, File>) : EmojiSource {
    override fun has(file: String): Boolean = assets.has(file) || file in packs()

    override fun open(file: String): InputStream? = assets.open(file) ?: packs()[file]?.let {
        try {
            FileInputStream(it)
        } catch (_: IOException) {
            null
        }
    }
}
