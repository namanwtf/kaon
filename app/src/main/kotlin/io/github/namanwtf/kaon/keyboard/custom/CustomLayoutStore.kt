package io.github.namanwtf.kaon.keyboard.custom

import android.content.Context
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.keyboard.AssetLayoutSource
import io.github.namanwtf.kaon.keyboard.LayoutRepository
import io.github.namanwtf.kaon.keyboard.LayoutSource
import io.github.namanwtf.kaon.settings.KaonPrefs
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * The user's own layouts on the phone: one [LayoutFile] each in `files/layouts/` (credential-encrypted storage, like every other
 * thing the user made: not readable before the first unlock after a restart, see [UserLayouts.source]). Files are small (at
 * most [LayoutLimits.MAX_FILE_BYTES]) and read only when a layout is opened or listed. Nothing here touches the network.
 */
class CustomLayoutStore(private val dir: File) : CustomLayoutFiles {

    override fun ids(): List<String> =
        (dir.list() ?: emptyArray()).filter { it.endsWith(SUFFIX) }.map { it.removeSuffix(SUFFIX) }.filter { CustomLayoutIds.isCustom(it) }.sorted()

    override fun read(id: String): String? {
        if (!CustomLayoutIds.isCustom(id)) return null
        val f = File(dir, id + SUFFIX)
        if (!f.isFile || f.length() > LayoutLimits.MAX_FILE_BYTES) return null
        return try {
            LayoutFile.decode(f.readBytes())
        } catch (_: IOException) {
            null
        }
    }

    /** Every custom layout that reads back, as (id, draft), in id order. */
    fun list(): List<Pair<String, LayoutDraft>> = ids().mapNotNull { id ->
        val text = read(id) ?: return@mapNotNull null
        val base = CustomLayoutIds.baseOf(id)
        (LayoutFile.parse(text) { it == base } as? LayoutFile.Result.Read)?.let { id to it.draft }
    }

    /**
     * Saves [draft] as the layout [id], or as a new layout when [id] is null (its id is made from the draft's base). Returns the
     * id, or null when [LayoutLimits.MAX_LAYOUTS] layouts are kept already, the base has no free number, or the file cannot be
     * written. The caller checks the draft ([LayoutRules]) first.
     */
    fun save(draft: LayoutDraft, id: String? = null): String? {
        val taken = ids()
        val target = when {
            id != null -> id.takeIf { CustomLayoutIds.isCustom(it) && CustomLayoutIds.baseOf(it) == draft.base } ?: return null
            taken.size >= LayoutLimits.MAX_LAYOUTS -> return null
            // a number once deleted is not given again (the keyboard remembers things per layout id, such as the language last
            // used in an app); only when all are used up is one taken again
            else -> CustomLayoutIds.next(draft.base, taken + retired()) ?: CustomLayoutIds.next(draft.base, taken) ?: return null
        }
        val bytes = LayoutFile.write(draft).toByteArray(Charsets.UTF_8)
        if (bytes.size > LayoutLimits.MAX_FILE_BYTES) return null
        return try {
            if (!dir.isDirectory && !dir.mkdirs()) return null
            val tmp = File(dir, "$target$SUFFIX.tmp")
            tmp.writeBytes(bytes)
            val f = File(dir, target + SUFFIX)
            if (!tmp.renameTo(f)) {
                tmp.delete()
                return null
            }
            changed()
            target
        } catch (_: IOException) {
            null
        }
    }

    /** Deletes the file of [id], leaving an empty mark so that its number is not used again; true if it is gone. */
    fun delete(id: String): Boolean {
        if (!CustomLayoutIds.isCustom(id)) return false
        val f = File(dir, id + SUFFIX)
        val gone = !f.exists() || f.delete()
        if (gone) {
            runCatching { File(dir, id + RETIRED).createNewFile() }
            changed()
        }
        return gone
    }

    private fun retired(): List<String> =
        (dir.list() ?: emptyArray()).filter { it.endsWith(RETIRED) }.map { it.removeSuffix(RETIRED) }

    companion object {
        const val DIR = "layouts"
        const val SUFFIX = ".layout"
        private const val RETIRED = ".deleted"

        private val counter = AtomicInteger()

        /** Counts saves and deletes in this process: the keyboard reads its layouts again when it changed. */
        val version: Int get() = counter.get()

        /** Told (on the thread that saved) after every save and delete. */
        val listeners = CopyOnWriteArrayList<() -> Unit>()

        private fun changed() {
            counter.incrementAndGet()
            for (l in listeners) runCatching { l() }
        }

        /** The store, or null before the first unlock after a restart (the folder is in credential-encrypted storage). */
        fun of(context: Context): CustomLayoutStore? =
            if (AppStorage.isUnlocked(context)) CustomLayoutStore(File(AppStorage.filesDir(context), DIR)) else null
    }
}

/** The layouts Kaon offers: the built-in ones and the user's own. */
object UserLayouts {
    /**
     * The layout source for [context]: the app's layouts and, once the phone has been unlocked since it started, the user's own.
     * Before the unlock a custom layout reads as its base layout ([UserLayoutSource]), as every other thing the user made is
     * left out then.
     */
    fun source(context: Context): LayoutSource = UserLayoutSource(AssetLayoutSource(context.assets), CustomLayoutStore.of(context))

    /** A [LayoutRepository] over [source]. */
    fun repository(context: Context): LayoutRepository = LayoutRepository(source(context))

    /**
     * Deletes the custom layout [id]; where it was in use its base layout takes its place ([CustomLayoutIds.afterDelete]), also
     * as the language open on the keyboard.
     */
    fun delete(context: Context, prefs: KaonPrefs, id: String): Boolean {
        val store = CustomLayoutStore.of(context) ?: return false
        val (enabled, current) = CustomLayoutIds.afterDelete(prefs.enabledLayouts, prefs.currentLayout, id)
        if (enabled != prefs.enabledLayouts) prefs.enabledLayouts = enabled
        if (current != prefs.currentLayout) prefs.currentLayout = current
        return store.delete(id)
    }
}
