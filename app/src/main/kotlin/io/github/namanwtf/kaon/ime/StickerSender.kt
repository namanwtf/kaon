package io.github.namanwtf.kaon.ime

import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import io.github.namanwtf.kaon.keyboard.emoji.EmojiController.StickerSend
import io.github.namanwtf.kaon.keyboard.stickers.Sticker
import io.github.namanwtf.kaon.keyboard.stickers.StickerMime
import io.github.namanwtf.kaon.keyboard.stickers.StickerProvider

/**
 * Sends a sticker (docs/STICKERS.md) the standard way: Android's rich content (commitContent) with a link from
 * [StickerProvider] and a read grant for that one picture, given to the app being typed in for as long as it needs it. Only to a
 * field that says it takes WebP pictures ([StickerMime]); anywhere else nothing is inserted and the caller says so. Nothing
 * else is sent with it: no text, no name of the file's place.
 */
object StickerSender {
    fun send(context: Context, ic: InputConnection?, info: EditorInfo?, sticker: Sticker, beforeSend: () -> Unit = {}): StickerSend {
        if (ic == null || info == null) return StickerSend.FAILED
        if (!StickerMime.accepts(EditorInfoCompat.getContentMimeTypes(info))) return StickerSend.NOT_ACCEPTED
        val uri = uri(context, sticker) ?: return StickerSend.FAILED
        beforeSend()
        val content = InputContentInfoCompat(uri, ClipDescription(sticker.emoji ?: "", arrayOf(StickerMime.WEBP)), null)
        val sent = try {
            InputConnectionCompat.commitContent(ic, info, content, InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        } catch (_: RuntimeException) {
            false // the app went away, or refused the link
        }
        return if (sent) StickerSend.SENT else StickerSend.FAILED
    }

    /** The sticker's link (content://<app>.stickers/...), or null when its file is not one the provider serves. */
    fun uri(context: Context, sticker: Sticker): Uri? = try {
        FileProvider.getUriForFile(context, context.packageName + StickerProvider.SUFFIX, sticker.file)
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * Opens Android's share sheet with the sticker, on the user's tap, where the field takes no pictures: the app they pick gets
     * to read that picture only. No permission is needed for it. False when it could not open.
     */
    fun share(context: Context, sticker: Sticker, title: String): Boolean {
        val uri = uri(context, sticker) ?: return false
        val send = Intent(Intent.ACTION_SEND).apply {
            type = StickerMime.WEBP
            putExtra(Intent.EXTRA_STREAM, uri) // Android hands the grant on with it to the app picked
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        } catch (_: RuntimeException) {
            false
        }
    }
}
