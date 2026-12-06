package io.github.namanwtf.kaon.voice.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.namanwtf.kaon.voice.BuildConfig
import io.github.namanwtf.kaon.voice.R
import io.github.namanwtf.kaon.voice.model.ModelFiles
import io.github.namanwtf.kaon.voice.model.ModelStore
import io.github.namanwtf.kaon.voice.session.DictationSession
import io.github.namanwtf.kaon.voice.session.SessionConfig
import io.github.namanwtf.kaon.voice.session.SessionFactory
import io.github.namanwtf.kaon.voice.session.SessionListener
import io.github.namanwtf.kaon.voiceclient.EndReason
import io.github.namanwtf.kaon.voiceclient.VoiceError
import java.io.IOException
import kotlin.concurrent.thread

/**
 * The add-on's only screen: privacy explanation, microphone permission, model status and import, and a
 * "try it" button that dictates in-process. Plain framework views on purpose: no UI library in a small APK.
 */
@Suppress("DEPRECATION") // startActivityForResult / requestPermissions: no androidx.activity dependency here
class OnboardingActivity : Activity() {

    private lateinit var store: ModelStore
    private lateinit var micStatus: TextView
    private lateinit var micButton: Button
    private lateinit var modelStatus: TextView
    private lateinit var modelDetail: TextView
    private lateinit var importButton: Button
    private lateinit var removeButton: Button
    private lateinit var tryButton: Button
    private lateinit var tryOutput: TextView

    private var session: DictationSession? = null
    /**
     * True once Android answered a request for the microphone with "no". Remembered across runs: after a permanent denial
     * Android shows no dialog any more, and only a remembered refusal lets the screen send the user to the system settings at
     * once instead of after one tap that seems to do nothing. It is cleared whenever the permission is granted, so a grant that
     * later runs out ("Only this time") or an "Ask every time" setting shows the normal Allow button again, not "Blocked".
     */
    private var micAskedOnce: Boolean
        get() = getSharedPreferences(UI_PREFS, MODE_PRIVATE).getBoolean(KEY_MIC_ASKED, false)
        set(v) = getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putBoolean(KEY_MIC_ASKED, v).apply()

    /** Set when the screen goes away: a running import stops at its next chunk and removes its temp file. */
    @Volatile private var importCancelled = false
    @Volatile private var importing = false
    private var hashingBundled = false
    private var hashedBundledOnce = false // one attempt per screen: an unreadable asset must not loop
    private var pendingImport: ModelStore.Prepared? = null
    private var pendingDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ModelStore(applicationContext)
        store.cleanupTemp() // a half-copied import from an earlier run that was killed
        setContentView(buildUi())
    }

    override fun onDestroy() {
        importCancelled = true
        pendingDialog?.dismiss()
        pendingDialog = null
        pendingImport?.let { store.discardImport(it) }
        pendingImport = null
        session?.cancel()
        session = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        // Never dictate from the background.
        session?.cancel()
        session = null
        tryButton.setText(R.string.try_start)
        super.onStop()
    }

    // --- UI ------------------------------------------------------------------------------------------

    private fun buildUi(): View {
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pad = dp(20)
        column.setPadding(pad, pad, pad, pad)

        column.addView(text(getString(R.string.app_name), 30f, R.color.kaon_text, bold = true))
        column.addView(text(getString(R.string.tagline), 15f, R.color.kaon_muted).also { margin(it, bottom = 16) })

        column.addView(card(getString(R.string.privacy_title)) { c ->
            c.addView(text(getString(R.string.privacy_body), 14f, R.color.kaon_text))
        })

        column.addView(card(getString(R.string.mic_title)) { c ->
            micStatus = text("", 14f, R.color.kaon_text)
            micButton = button(getString(R.string.mic_allow)) { onMicButton() }
            c.addView(micStatus)
            c.addView(micButton)
        })

        column.addView(card(getString(R.string.model_title)) { c ->
            modelStatus = text("", 14f, R.color.kaon_text)
            modelDetail = text("", 13f, R.color.kaon_muted)
            importButton = button(getString(R.string.model_import)) { pickModel() }
            removeButton = button(getString(R.string.model_remove)) {
                store.removeImported()
                toast(getString(R.string.import_removed))
                refresh()
            }
            c.addView(modelStatus)
            c.addView(modelDetail)
            c.addView(text(getString(R.string.model_import_hint), 12f, R.color.kaon_muted).also { margin(it, top = 8) })
            c.addView(importButton)
            c.addView(removeButton)
        })

        column.addView(card(getString(R.string.try_title)) { c ->
            tryOutput = text(getString(R.string.try_hint), 15f, R.color.kaon_muted)
            tryButton = button(getString(R.string.try_start)) { onTryButton() }
            c.addView(tryOutput)
            c.addView(tryButton)
        })

        column.addView(text(getString(R.string.about_body, BuildConfig.WHISPER_CPP_TAG, BuildConfig.VERSION_NAME), 12f, R.color.kaon_muted).also { margin(it, top = 8) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setBackgroundColor(getColor(R.color.kaon_navy))
        }
        // Targeting a recent SDK draws edge to edge: keep the content clear of the system bars.
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        return scroll
    }

    private fun refresh() {
        // Microphone
        val granted = micGranted()
        if (granted && micAskedOnce) micAskedOnce = false
        micStatus.text = when {
            granted -> getString(R.string.mic_granted)
            micAskedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> getString(R.string.mic_blocked)
            else -> getString(R.string.mic_denied)
        }
        micStatus.setTextColor(getColor(if (granted) R.color.kaon_ok else R.color.kaon_warn))
        micButton.visibility = if (granted) View.GONE else View.VISIBLE
        micButton.text = getString(
            if (micAskedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) R.string.mic_open_settings else R.string.mic_allow,
        )

        // Model
        val st = store.status()
        when (st.kind) {
            ModelStore.Kind.MISSING -> {
                modelStatus.text = getString(R.string.model_missing)
                modelStatus.setTextColor(getColor(R.color.kaon_warn))
                modelDetail.text = vadLine(st)
            }
            else -> {
                val size = Formatter.formatShortFileSize(this, st.sizeBytes)
                modelStatus.text = getString(
                    if (st.kind == ModelStore.Kind.BUNDLED) R.string.model_bundled else R.string.model_imported,
                    st.name ?: "", size,
                )
                modelStatus.setTextColor(getColor(R.color.kaon_ok))
                val check = when {
                    st.verified -> getString(R.string.model_verified)
                    st.sha256 != null -> getString(R.string.model_unverified, ModelFiles.abbreviate(st.sha256))
                    st.kind == ModelStore.Kind.BUNDLED -> getString(R.string.model_checking)
                    else -> ""
                }
                if (st.kind == ModelStore.Kind.BUNDLED && st.sha256 == null && !hashedBundledOnce) hashBundledModel()
                modelDetail.text = listOf(check, vadLine(st)).filter { it.isNotEmpty() }.joinToString("\n")
            }
        }
        removeButton.visibility = if (st.kind == ModelStore.Kind.IMPORTED) View.VISIBLE else View.GONE
        tryButton.isEnabled = st.kind != ModelStore.Kind.MISSING
    }

    /** Computes the bundled model's checksum off the main thread (cached afterwards), then refreshes the screen. */
    private fun hashBundledModel() {
        if (hashingBundled || hashedBundledOnce) return
        hashingBundled = true
        hashedBundledOnce = true
        thread(name = "kaon-voice-hash") {
            store.bundledSha256()
            runOnUiThread {
                hashingBundled = false
                if (!isDestroyed) refresh()
            }
        }
    }

    private fun vadLine(st: ModelStore.Status) = getString(if (st.vad) R.string.model_vad_on else R.string.model_vad_off)

    // --- microphone ----------------------------------------------------------------------------------

    private fun micGranted() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun onMicButton() {
        if (micAskedOnce && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC && grantResults.isNotEmpty()) micAskedOnce = grantResults[0] != PackageManager.PERMISSION_GRANTED
        refresh()
    }

    // --- model import --------------------------------------------------------------------------------

    private fun pickModel() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        startActivityForResult(intent, REQ_PICK_MODEL)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_PICK_MODEL || resultCode != RESULT_OK || uri == null || importing) return
        modelStatus.setTextColor(getColor(R.color.kaon_text))
        modelStatus.text = getString(R.string.model_importing, "")
        importButton.isEnabled = false
        importing = true
        importCancelled = false
        thread(name = "kaon-voice-import") {
            var lastShownMb = -1L
            val result = try {
                store.prepareImport(uri) { bytes ->
                    if (importCancelled) throw IOException("cancelled")
                    val mb = bytes shr 22 // update the text every 4 MB
                    if (mb != lastShownMb) {
                        lastShownMb = mb
                        runOnUiThread {
                            if (!isDestroyed) modelStatus.text = getString(R.string.model_importing, Formatter.formatShortFileSize(this, bytes))
                        }
                    }
                }
            } catch (e: IOException) {
                importing = false
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    importButton.isEnabled = true
                    toast(getString(R.string.import_failed, e.message ?: ""))
                    refresh()
                }
                return@thread
            }
            runOnUiThread {
                importing = false
                if (isDestroyed || importCancelled) { // the screen is gone: nothing to show, nothing to keep
                    store.discardImport(result)
                    return@runOnUiThread
                }
                importButton.isEnabled = true
                if (result.knownName != null) {
                    if (store.commitImport(result)) toast(getString(R.string.import_verified, ModelStore.displayName(result.knownName)))
                    else { store.discardImport(result); toast(getString(R.string.import_failed, "could not install the file")) }
                    refresh()
                } else {
                    confirmUnknown(result)
                }
            }
        }
    }

    private fun confirmUnknown(p: ModelStore.Prepared) {
        pendingImport = p
        fun finishWith(use: Boolean) {
            if (pendingImport !== p) return
            pendingImport = null
            pendingDialog = null
            if (!use || !store.commitImport(p)) store.discardImport(p)
            if (!isDestroyed) refresh()
        }
        pendingDialog = AlertDialog.Builder(this)
            .setTitle(R.string.import_unknown_title)
            .setMessage(getString(R.string.import_unknown_body, p.sha256))
            .setPositiveButton(R.string.import_use) { _, _ -> finishWith(true) }
            .setNegativeButton(R.string.import_cancel) { _, _ -> finishWith(false) }
            .setOnCancelListener { finishWith(false) }
            .show()
    }

    // --- try it --------------------------------------------------------------------------------------

    private fun onTryButton() {
        val running = session
        if (running != null) {
            running.stop()
            return
        }
        if (!micGranted()) {
            onMicButton()
            return
        }
        tryOutput.setTextColor(getColor(R.color.kaon_muted))
        tryOutput.text = getString(R.string.try_listening)
        val listener = object : SessionListener {
            private val ui = { block: () -> Unit -> runOnUiThread(block) }
            override fun onReady() {}
            override fun onSpeechStarted() {}
            override fun onPartial(text: String) = ui { tryOutput.setTextColor(getColor(R.color.kaon_muted)); tryOutput.text = text }
            override fun onFinal(text: String, language: String?, utterance: Int) =
                ui { tryOutput.setTextColor(getColor(R.color.kaon_text)); tryOutput.text = text }
            override fun onLevel(level: Float) {}
            override fun onError(error: VoiceError, message: String?) =
                ui { tryOutput.text = getString(R.string.try_error, message ?: error.name) }
            override fun onEnded(reason: EndReason) = ui {
                session = null
                tryButton.setText(R.string.try_start)
                if (reason == EndReason.NO_SPEECH) tryOutput.text = getString(R.string.try_no_speech)
            }
        }
        val s = SessionFactory.create(applicationContext, SessionConfig(), listener)
        if (s == null) {
            refresh()
            return
        }
        session = s
        tryButton.setText(R.string.try_stop)
        s.start()
    }

    // --- view helpers --------------------------------------------------------------------------------

    private fun card(title: String, fill: (LinearLayout) -> Unit): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(16)
            setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                setColor(getColor(R.color.kaon_card))
                cornerRadius = dp(20).toFloat()
            }
        }
        c.addView(text(title, 17f, R.color.kaon_text, bold = true).also { margin(it, bottom = 6) })
        fill(c)
        c.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .also { it.bottomMargin = dp(12) }
        return c
    }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(getColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(0f, 1.15f)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(getColor(R.color.kaon_blue))
            cornerRadius = dp(14).toFloat()
        }
        minHeight = dp(48)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .also { it.topMargin = dp(10); it.gravity = Gravity.START }
    }

    private fun margin(v: View, top: Int = 0, bottom: Int = 0) {
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .also { it.topMargin = dp(top); it.bottomMargin = dp(bottom) }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val REQ_MIC = 1
        const val REQ_PICK_MODEL = 2
        const val UI_PREFS = "kaon_voice_ui"
        const val KEY_MIC_ASKED = "mic_asked"
    }
}
