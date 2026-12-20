package io.github.namanwtf.kaon.ime

import android.content.Context
import android.content.SharedPreferences
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.directboot.AppStorage
import io.github.namanwtf.kaon.langpacks.LanguagePack
import io.github.namanwtf.kaon.langpacks.PackFileKind
import java.util.Locale

/**
 * The keyboard's one-line notice for a language whose pack is not on the phone (docs/MULTILANGUAGE.md, "Language packs").
 *
 * Who meets it: someone who used one of the languages added after 0.1.30 in a version that carried their data in the APK
 * (0.1.31, 0.1.32) and updated. The layout is still switched on, but types without its dictionary, its Latin-letters table and
 * its emoji names until the pack is downloaded: a Bengali Latin-letters layout then writes plain Latin. So, at the start of a
 * field where that layout is in use, the suggestion strip says what is missing and offers Download, which opens Settings,
 * Languages with the pack's confirmation (nothing is fetched by the keyboard, and nothing before a tap there).
 *
 * Kept quiet: once per layout per app version, and again only if the layout is still used without its pack [AGAIN_MS] later.
 * Typing, another field or the microphone takes it away (that counts as seen). Never before the first unlock (the packs are in
 * credential-encrypted storage), never in a password field, never for a layout of 0.1.30 (their data is in the APK).
 *
 * When the packs' release is not published yet (the last download said so, [markUnpublished]), the notice says that calmly
 * instead, until a pack arrives, the app is updated or [UNPUBLISHED_MS] have passed (the release may have come meanwhile:
 * the notice then offers Download again).
 */
class PackNotice(private val store: Store, private val version: Int) {

    /**
     * Where the times it was shown are kept: a few numbers per layout id, no text of the user's; and the release found not
     * published, as `tag:versionCode:time`.
     */
    interface Store {
        fun shown(layout: String): Pair<Int, Long>?
        fun setShown(layout: String, version: Int, at: Long)
        fun unpublished(): String?
        fun setUnpublished(release: String?)
    }

    /** Whether the notice is due for [layout] now: never shown in this version, or shown long enough ago. */
    fun due(layout: String, now: Long): Boolean {
        val (v, at) = store.shown(layout) ?: return true
        return v != version || now - at >= AGAIN_MS || now < at
    }

    fun shown(layout: String, now: Long) = store.setShown(layout, version, now)

    /**
     * The release of the packs answered "not published" ([release]) at [now], in this version of the app; null: a pack arrived,
     * the notice offers Download again.
     */
    fun markUnpublished(release: String?, now: Long = System.currentTimeMillis()) =
        store.setUnpublished(release?.let { "$it:$version:$now" })

    /**
     * The packs of [release] were found not published yet by a download of this version of the app less than [UNPUBLISHED_MS]
     * ago (so the notice says so instead of offering Download). Older, or from another version: Download is offered again.
     */
    fun unpublished(release: String, now: Long = System.currentTimeMillis()): Boolean {
        val parts = store.unpublished()?.split(':') ?: return false
        if (parts.size != 3 || parts[0] != release || parts[1].toIntOrNull() != version) return false
        val at = parts[2].toLongOrNull() ?: return false
        return now >= at && now - at < UNPUBLISHED_MS
    }

    /**
     * The notice's words for [layout], whose pack is [pack]: what it needs, how big ([missingBytes]: what a download would fetch
     * now, only the missing files of a pack partly on the phone), or that it is not available yet.
     */
    fun text(
        context: Context,
        layout: String,
        pack: LanguagePack,
        release: String,
        now: Long = System.currentTimeMillis(),
        missingBytes: Long = pack.downloadBytes,
    ): String {
        val name = languageName(pack.id)
        return when {
            unpublished(release, now) -> context.getString(R.string.pack_notice_unpublished, name)
            // a Latin-letters layout writes the language's script only with its table
            layout.contains("_translit_") && PackFileKind.TRANSLIT in pack.kinds ->
                context.getString(R.string.pack_notice_script, name, megabytes(missingBytes))
            else -> context.getString(R.string.pack_notice_words, name, megabytes(missingBytes))
        }
    }

    // the same words as Settings, Languages uses for the pack (its name, and MB of 1,048,576 bytes rounded up to a tenth),
    // written here so that the keyboard's code never refers to the settings screens (UpdaterBoundaryTest)
    private fun languageName(id: String): String {
        val name = Locale.forLanguageTag(id).getDisplayName(Locale.getDefault())
        return if (name.isBlank() || name == id) id else name.replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

    private fun megabytes(bytes: Long): String {
        val tenths = (bytes.coerceAtLeast(0) * 10 + 1_048_575) / 1_048_576
        return "${tenths / 10}.${tenths % 10} MB"
    }

    /** The notice's [Store] in the app's credential-encrypted preferences (a file of its own, not a setting). */
    class Prefs(private val prefs: SharedPreferences) : Store {
        override fun shown(layout: String): Pair<Int, Long>? {
            val v = prefs.getString(KEY_SHOWN + layout, null) ?: return null
            val parts = v.split(':')
            val version = parts.getOrNull(0)?.toIntOrNull() ?: return null
            val at = parts.getOrNull(1)?.toLongOrNull() ?: return null
            return version to at
        }

        override fun setShown(layout: String, version: Int, at: Long) {
            prefs.edit().putString(KEY_SHOWN + layout, "$version:$at").apply()
        }

        override fun unpublished(): String? = prefs.getString(KEY_UNPUBLISHED, null)

        override fun setUnpublished(release: String?) {
            prefs.edit().apply { if (release == null) remove(KEY_UNPUBLISHED) else putString(KEY_UNPUBLISHED, release) }.apply()
        }
    }

    companion object {
        /** Shown again, for a layout still used without its pack, after 30 days (or after an update of the app). */
        const val AGAIN_MS = 30L * 24 * 60 * 60 * 1000

        /** How long "not available yet" is believed without a new attempt: a week, then Download is offered again. */
        const val UNPUBLISHED_MS = 7L * 24 * 60 * 60 * 1000

        /** The preferences file: when the notice was shown, per layout id. Credential-encrypted, read only after the unlock. */
        const val FILE = "kaon_pack_notice"

        /** The layout whose pack the notice's Download asks Settings, Languages to offer (an extra of the launcher intent). */
        const val EXTRA_LAYOUT = "io.github.namanwtf.kaon.extra.PACK_FOR_LAYOUT"
        private const val KEY_SHOWN = "shown."
        private const val KEY_UNPUBLISHED = "unpublished"

        fun from(context: Context, version: Int): PackNotice = PackNotice(Prefs(AppStorage.prefs(context, FILE)), version)

        /** Whether [layout] can need a pack at all, without reading anything: the layouts added after 0.1.30. */
        fun mayNeedPack(layout: String): Boolean = layout in AddedLayouts.AFTER_0_1_30
    }
}
