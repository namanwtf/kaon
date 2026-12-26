package io.github.namanwtf.kaon.langpacks

import android.content.Context
import io.github.namanwtf.kaon.directboot.AppStorage
import java.io.File

/**
 * The "Emoji in your languages" downloads on the phone (docs/EMOJI.md): for a language other than English, the words, short
 * phrases and topics that suggest an emoji, and Korean's emoji names, downloaded on a tap in Settings, Typing, into
 * `no_backup/emojipacks/` (credential-encrypted, private to Kaon, left out of Android's backup), pinned by
 * `assets/emojipacks.tsv` and its own release (`emoji-packs-N`). Nothing here goes online: the download is the settings'.
 *
 * The keyboard reads these files where it reads its emoji files ([LanguagePacks.emojiSource]), only when the emoji data is
 * loaded (on its loading thread). Which files are there is asked once and kept: for whoever never downloaded one it is one
 * lookup of a folder that does not exist. A download or a deletion calls [changed]: the keyboard reads its emoji data again.
 * Without a file the language suggests and searches emoji exactly as Kaon 0.1.37.
 */
object EmojiPacks {
    const val FOLDER = "emojipacks"

    fun folder(context: Context): File = File(AppStorage.noBackupFilesDir(context), FOLDER)

    @Volatile
    private var catalogRead: LanguagePackCatalog? = null

    /** The catalog in the APK (read once, a few KB). */
    fun catalog(context: Context): LanguagePackCatalog = catalogRead ?: synchronized(this) {
        catalogRead ?: context.applicationContext.assets.open(PackFlavor.EMOJI.asset)
            .use { LanguagePackCatalog.parse(it, PackFlavor.EMOJI) }
            .also { catalogRead = it }
    }

    fun store(context: Context): LanguagePackStore = LanguagePackStore(folder(context), catalog(context))

    @Volatile
    private var cached: Map<String, File>? = null

    /** Counts [changed] calls: the keyboard compares it at each field start, to read its emoji data again. */
    @Volatile
    var version: Int = 0
        private set

    /** The verified files by local name (`suggest_de.txt`); none before the first unlock (credential-encrypted storage). */
    fun files(context: Context): Map<String, File> {
        cached?.let { return it }
        if (!AppStorage.isUnlocked(context)) return emptyMap()
        val found = runCatching { store(context).verifiedFiles() }.getOrDefault(emptyMap())
        cached = found
        return found
    }

    /** A download or a deletion in this process: the folder is looked at again, and the keyboard reads its emoji data again. */
    fun changed() {
        cached = null
        version++
    }
}
