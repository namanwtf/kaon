package io.github.namanwtf.kaon.testing

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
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
        val field = NotingEditText(this)
        field.contentDescription = FIELD_DESCRIPTION
        field.inputType = intent.getIntExtra(EXTRA_INPUT_TYPE, InputType.TYPE_CLASS_TEXT)
        field.contentTypes = intent.getStringArrayExtra(EXTRA_CONTENT_TYPES)
        // for the tests' failure messages: which key events the field was given (a key event, unlike committed text, is
        // dropped by the system when the window does not have the focus)
        field.setOnFocusChangeListener { _, has -> InputViewEvents.state { "test field ${if (has) "has" else "lost"} the focus in its window" } }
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

    /**
     * The field, noting for the tests' failure messages which connections the keyboard was given and what reached them (key
     * codes and lengths only). Everything else is the plain [EditText].
     */
    private class NotingEditText(context: Context) : EditText(context) {
        private var connections = 0

        /** The pictures the field says it takes ([EXTRA_CONTENT_TYPES]); null: none, as a plain EditText. */
        var contentTypes: Array<String>? = null

        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
            val plain = super.onCreateInputConnection(outAttrs) ?: return null
            val n = ++connections
            InputViewEvents.state { "test field made connection $n" }
            val types = contentTypes
            val ic = if (types == null) plain else {
                androidx.core.view.inputmethod.EditorInfoCompat.setContentMimeTypes(outAttrs, types)
                // a picture sent by the keyboard: read at once with the grant it came with, then let go, as a messenger does
                androidx.core.view.inputmethod.InputConnectionCompat.createWrapper(plain, outAttrs) { info, flags, _ ->
                    val granted = flags and androidx.core.view.inputmethod.InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0
                    try {
                        if (granted) info.requestPermission()
                        val bytes = context.contentResolver.openInputStream(info.contentUri)?.use { it.readBytes() }
                        received += Received(info.contentUri, info.description.getMimeType(0), granted, bytes)
                        true
                    } catch (e: Exception) {
                        received += Received(info.contentUri, info.description.getMimeType(0), granted, null)
                        false
                    } finally {
                        if (granted) info.releasePermission()
                    }
                }
            }
            return object : InputConnectionWrapper(ic, false) {
                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    InputViewEvents.state {
                        "test field's connection $n got ${KeyEvent.keyCodeToString(event.keyCode)} ${if (event.action == KeyEvent.ACTION_DOWN) "down" else "up"}"
                    }
                    return super.sendKeyEvent(event)
                }

                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    InputViewEvents.state { "test field's connection $n got ${text?.length ?: 0} characters" }
                    return super.commitText(text, newCursorPosition)
                }
            }
        }
    }

    /** A picture the field was given (rich content): its link, its type, whether a read grant came with it, its bytes as read. */
    class Received(val uri: android.net.Uri, val mime: String, val granted: Boolean, val bytes: ByteArray?)

    companion object {
        const val EXTRA_INPUT_TYPE = "kaon.test.inputType"

        /** String array: the MIME types of the pictures the field takes (EditorInfoCompat.setContentMimeTypes). */
        const val EXTRA_CONTENT_TYPES = "kaon.test.contentTypes"

        /** What the fields were given, newest last (the tests clear it). */
        val received: MutableList<Received> = java.util.Collections.synchronizedList(ArrayList())
        const val FIELD_DESCRIPTION = "kaon-test-field"
    }
}
