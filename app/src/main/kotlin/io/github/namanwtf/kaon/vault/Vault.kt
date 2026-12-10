package io.github.namanwtf.kaon.vault

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.namanwtf.kaon.ime.UserDictionaryStore
import io.github.namanwtf.kaon.personal.PersonalDetailsStore
import java.io.File
import java.util.Base64

/**
 * The process-wide [Sealer] for everything Kaon learns. The keyboard service and the settings run in one process and share it,
 * so the data key is unwrapped once.
 *
 * The wrapped data key is `files/learned/vault.key`; the master key is in the Android Keystore. Without a Keystore (Robolectric,
 * or a system that has none) the master key lives in memory only ([MemoryMasterKey]): learned data then lasts until the process
 * ends, and is still never written in plain text.
 */
object Vault {
    /** Replaced by tests that want their own sealer. */
    @Volatile
    var factory: ((Context) -> Sealer)? = null

    private val sealers = HashMap<String, Sealer>()

    const val KEY_FILE = "vault.key"

    @Synchronized
    fun sealer(context: Context): Sealer {
        factory?.let { return it(context) }
        val dir = File(io.github.namanwtf.kaon.directboot.AppStorage.filesDir(context), FOLDER)
        return sealers.getOrPut(dir.absolutePath) {
            val master: MasterKey = if (KeystoreMasterKey.available()) KeystoreMasterKey(strongBox = hasStrongBox(context)) else MemoryMasterKey()
            EnvelopeSealer(master, File(dir, KEY_FILE), labelOf = ::labelOf)
        }
    }

    /**
     * The label a sealed file of the learned folder was sealed with, from its name, or null for a file this does not know:
     * lets the sealer check that a kept data key opens the data before it puts the key back.
     */
    fun labelOf(file: File): String? = when (file.name) {
        PersonalDetailsStore.FILE_NAME -> PersonalDetailsStore.LABEL
        io.github.namanwtf.kaon.keyboard.touch.TouchModelStore.FILE_NAME -> io.github.namanwtf.kaon.keyboard.touch.TouchModelStore.LABEL
        io.github.namanwtf.kaon.shortcuts.OwnWordsStore.FILE_NAME -> io.github.namanwtf.kaon.shortcuts.OwnWordsStore.LABEL
        else -> UserDictionaryStore.sealedLabelOf(file.name)
    }

    /**
     * Unwraps the data key on a background thread, so that nothing on the main thread waits for the Keystore later (the
     * keyboard calls this when it starts; code on the main thread checks [Sealer.isReady]).
     */
    fun warmUp(context: Context) {
        sealer(context).prepare()
    }

    /** The folder of learned data under the app's private files ([io.github.namanwtf.kaon.ui.state.BackgroundFacts.LEARNED_FOLDER]). */
    const val FOLDER = "learned"

    private fun hasStrongBox(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            runCatching { context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE) }.getOrDefault(false)
}

/**
 * A sealed value stored as text (inside a preferences file): [PREFIX] and the sealed blob in Base64. A stored value without the
 * prefix is the plain text of 0.1.8, which the caller reads once and then stores sealed.
 */
object SealedText {
    const val PREFIX = "kaon-sealed:"

    sealed class Opened {
        /** The text; [legacy]: it was stored in plain text (0.1.8) and should now be stored sealed. */
        class Text(val text: String, val legacy: Boolean) : Opened()

        /** Can never be opened: forget it. */
        object Lost : Opened()

        /** The key could not be used now: leave the stored value as it is. */
        object Unavailable : Opened()
    }

    fun isSealed(stored: String): Boolean = stored.startsWith(PREFIX)

    /** @throws VaultUnavailable */
    fun seal(sealer: Sealer, label: String, text: String): String =
        PREFIX + Base64.getEncoder().encodeToString(sealer.seal(text.toByteArray(Charsets.UTF_8), label))

    fun open(sealer: Sealer, label: String, stored: String): Opened {
        if (!isSealed(stored)) return Opened.Text(stored, legacy = stored.isNotEmpty())
        return try {
            val blob = Base64.getDecoder().decode(stored.substring(PREFIX.length))
            Opened.Text(String(sealer.open(blob, label), Charsets.UTF_8), legacy = false)
        } catch (e: IllegalArgumentException) {
            Opened.Lost // not Base64: damaged
        } catch (e: SealedDataLost) {
            Opened.Lost
        } catch (e: VaultUnavailable) {
            Opened.Unavailable
        }
    }
}
