package io.github.namanwtf.kaon.spell

/**
 * What the keyboard tells the spell checker, in memory only (both run in Kaon's process). Two facts, no text:
 *
 *  - [privateField]: the field Kaon's keyboard was last started in is one where nothing may be learned (a password field, an
 *    app that asks for no personalised learning such as an incognito tab, or Kaon's own incognito switch). The spell checker
 *    then answers nothing at all. Android does not tell a spell checker what kind of field a text is in, so this is known only
 *    while Kaon is the keyboard; Android's own text boxes never ask a spell checker about a password field anyway.
 *  - [keyboardRunning]: the keyboard service exists. Then the learned words the spell checker read are the keyboard's too, and
 *    the keyboard decides when they leave memory; otherwise the spell checker frees them itself when it is idle.
 */
object SpellCheckGate {
    @Volatile
    var privateField: Boolean = false
        private set

    @Volatile
    var keyboardRunning: Boolean = false
        private set

    /** A field started in Kaon's keyboard; [isPrivate]: nothing typed in it may be learned. */
    fun fieldStarted(isPrivate: Boolean) {
        privateField = isPrivate
    }

    /** The keyboard service was made ([running] true) or has ended (false: no field of it is current any more). */
    fun keyboard(running: Boolean) {
        keyboardRunning = running
        if (!running) privateField = false
    }
}
