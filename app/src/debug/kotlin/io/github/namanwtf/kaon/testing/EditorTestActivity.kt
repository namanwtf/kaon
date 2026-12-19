package io.github.namanwtf.kaon.testing

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import io.github.namanwtf.kaon.ime.InputViewEvents

/**
 * Debug builds only (this file lives in src/debug and never ships): one focused text field that asks for the keyboard,
 * so the emulator tests have something to type into. [EXTRA_INPUT_TYPE] picks the field's input type; the default is
 * plain text without any automatic capitalisation.
 */
class EditorTestActivity : Activity() {

    lateinit var editor: EditText
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val field = EditText(this)
        field.contentDescription = FIELD_DESCRIPTION
        field.inputType = intent.getIntExtra(EXTRA_INPUT_TYPE, InputType.TYPE_CLASS_TEXT)
        // for the tests' failure messages: which key events the field was given (a key event, unlike committed text, is
        // dropped by the system when the window does not have the focus)
        field.setOnKeyListener { _, code, e ->
            InputViewEvents.state { "test field got ${KeyEvent.keyCodeToString(code)} ${if (e.action == KeyEvent.ACTION_DOWN) "down" else "up"}" }
            false
        }
        editor = field
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(root)
        field.requestFocus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        InputViewEvents.state { "test field's window ${if (hasFocus) "has" else "lost"} the focus" }
        if (hasFocus) showKeyboard()
    }

    /** Asks the system to show the keyboard for the field (also called by the tests when it has been hidden). */
    fun showKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        editor.post {
            editor.requestFocus()
            imm.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    companion object {
        const val EXTRA_INPUT_TYPE = "kaon.test.inputType"
        const val FIELD_DESCRIPTION = "kaon-test-field"
    }
}
