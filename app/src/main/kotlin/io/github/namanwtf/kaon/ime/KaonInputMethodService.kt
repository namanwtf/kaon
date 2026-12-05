package io.github.namanwtf.kaon.ime

import android.inputmethodservice.InputMethodService
import android.view.View

/** Kaon's input method. This is the scaffold placeholder; the real keyboard lands in the IME core PR. */
class KaonInputMethodService : InputMethodService() {
    override fun onCreateInputView(): View = PlaceholderKeyboardView(this) { text ->
        currentInputConnection?.commitText(text, 1)
    }
}
