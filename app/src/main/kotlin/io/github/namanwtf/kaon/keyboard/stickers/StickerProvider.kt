package io.github.namanwtf.kaon.keyboard.stickers

import androidx.core.content.FileProvider

/**
 * Hands one sticker at a time to the app it is sent to (docs/STICKERS.md), and nothing else: not exported, it serves only
 * `files/stickers/pack/` and `files/stickers/own/` (`res/xml/sticker_paths.xml`), read-only, and only to an app that was given
 * the one picture's link for that send (the keyboard's commitContent, or the share sheet the user opens): a temporary grant.
 */
class StickerProvider : FileProvider() {
    companion object {
        /** The authority after the application id. */
        const val SUFFIX = ".stickers"
    }
}
