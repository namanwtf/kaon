package io.github.namanwtf.kaon.spell

/**
 * What the keyboard tells the spell checker, in memory only (both run in Kaon's process). One fact, no text:
 * [privateField], the field Kaon's keyboard is in now is one where nothing may be learned (a password field, an app that
 * asks for no personalised learning such as an incognito tab, or Kaon's own incognito switch, also when it is switched on in
 * the middle of a field). The spell checker then answers nothing at all.
 *
 * Its limits, as they are:
 *  - It works only while Kaon is the active keyboard. Android does not tell a spell checker what kind of field a text is in,
 *    so with another keyboard Kaon cannot know; Android's own text boxes never ask a spell checker about a password field.
 *  - It is one value for the whole process, not per app: it follows the field the keyboard was last started in, whichever
 *    app asks the spell checker.
 *  - It starts open (false), and starts open again whenever Kaon's process starts and when the keyboard service ends, until
 *    the keyboard is next started in a field.
 */
object SpellCheckGate {
    @Volatile
    var privateField: Boolean = false
        private set

    /** A field started in Kaon's keyboard, or its incognito switch changed; [isPrivate]: nothing typed in it may be learned. */
    fun fieldStarted(isPrivate: Boolean) {
        privateField = isPrivate
    }

    /** The keyboard service was made ([running] true) or has ended (false: no field of it is current any more). */
    fun keyboard(running: Boolean) {
        if (!running) privateField = false
    }
}
