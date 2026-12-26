package io.github.namanwtf.kaon.keyboard.stickers

import android.content.res.Resources
import io.github.namanwtf.kaon.R

/**
 * The stickers' texts that are lines of a string array, not string resources (res/values/strings_stickers.xml says why: each
 * string resource costs the APK about 350 bytes): their indexes, in the order of the lines. [Pack] are those of
 * sticker_pack_texts, which the offline edition says in its own words.
 */
object StickerText {
    const val RECENT = 0
    const val SEARCH_HINT = 1
    const val DESCRIPTION = 2
    const val OWN_ITEM = 3
    const val NOT_ACCEPTED = 4
    const val FAILED = 5
    const val REMOVE_RECENT = 6
    const val REMOVED_RECENT = 7
    const val STORED = 8
    const val NOT_PUBLISHED = 9
    const val DELETE_TITLE = 10
    const val DELETE_BODY = 11
    const val ADD = 12
    const val ADDING = 13
    const val FULL = 14
    const val REMOVE_TITLE = 15
    const val REMOVE_BODY = 16
    const val NOTE = 17
    const val NOTICE_TITLE = 18
    const val NAV_SUMMARY = 19
    const val COUNT = 20

    object Pack {
        const val MISSING = 0
        const val FAILED = 1
        const val CONFIRM_TITLE = 2
        const val CONFIRM_BODY = 3
        const val FROM = 4
        const val INTRO = 5
        const val COUNT = 6
    }

    /** Line [index] of sticker_texts, with [args] put in. */
    fun get(res: Resources, index: Int, vararg args: Any): String = format(res.getStringArray(R.array.sticker_texts)[index], args)

    /** [line] with [args] put in, numbers written as the phone writes them (as getString does). */
    fun format(line: String, args: Array<out Any>): String = if (args.isEmpty()) line else String.format(java.util.Locale.getDefault(), line, *args)
}
