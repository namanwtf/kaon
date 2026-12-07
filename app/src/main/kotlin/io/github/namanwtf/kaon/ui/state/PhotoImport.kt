package io.github.namanwtf.kaon.ui.state

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import io.github.namanwtf.kaon.R
import io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.settings.KaonPrefs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Brings in the photo the user picked and then uses it. It runs in the app's own scope, not the screen's: a fold, a turn of
 * the phone or Back while the photo is processed neither loses it nor leaves an unused copy behind (it is used when it is
 * ready, or deleted if the import was cancelled). One import at a time; nothing runs once it is done.
 */
object PhotoImport {
    sealed interface State {
        data object Idle : State
        data object Working : State
        data class Failed(@StringRes val text: Int) : State
    }

    private val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> get() = mutableState

    /** True while the system photo picker is open for us (the settings are in the background then, but not left). */
    @Volatile
    var picking = false

    /** True while a photo is picked or processed: the stored photo must not be tidied away meanwhile. */
    val busy: Boolean get() = picking || mutableState.value == State.Working

    @OptIn(ExperimentalCoroutinesApi::class)
    internal var dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    internal var main: CoroutineDispatcher = Dispatchers.Main
    private val scope = CoroutineScope(SupervisorJob())
    private var job: Job? = null

    /**
     * Opens the photo picker through [launch]. If it cannot open (no app to pick with, or the launcher is gone), [picking]
     * does not stay on, which would keep a photo from ever being tidied away, and the user is told. Returns whether it opened.
     */
    fun pick(launch: () -> Unit): Boolean {
        picking = true
        return try {
            launch()
            true
        } catch (e: RuntimeException) {
            picking = false
            mutableState.value = State.Failed(R.string.ui_th_photo_no_picker)
            false
        }
    }

    /** Imports [uri] and uses it. */
    fun start(context: Context, prefs: KaonPrefs, uri: Uri): Job {
        val app = context.applicationContext
        return start(app, prefs) { PhotoThemeStore.import(app, uri) }
    }

    internal fun start(context: Context, prefs: KaonPrefs, work: () -> PhotoThemeStore.Result): Job {
        picking = false
        job?.cancel()
        mutableState.value = State.Working
        val app = context.applicationContext
        val launched = scope.launch(dispatcher) {
            val result = work()
            withContext(main + kotlinx.coroutines.NonCancellable) {
                if (!this@launch.isActive) {
                    // cancelled (Remove photo, or another photo picked meanwhile): keep nothing that is not in use
                    if (prefs.keyboardTheme != ThemeGallery.PHOTO && job === this@launch.coroutineContext[Job]) PhotoThemeStore.remove(app)
                    return@withContext
                }
                mutableState.value = when (result) {
                    is PhotoThemeStore.Result.Saved -> {
                        ThemeChoice.select(prefs, ThemeGallery.PHOTO)
                        State.Idle
                    }
                    PhotoThemeStore.Result.Unreadable -> State.Failed(R.string.ui_th_photo_unreadable)
                    PhotoThemeStore.Result.TooSmall -> State.Failed(R.string.ui_th_photo_too_small)
                    PhotoThemeStore.Result.TooLarge -> State.Failed(R.string.ui_th_photo_too_large)
                }
            }
        }
        job = launched
        return launched
    }

    /** Stops the import in progress, if any: what it stores is deleted unless the photo theme is in use. */
    fun cancel() {
        job?.let {
            it.cancel()
            if (mutableState.value == State.Working) mutableState.value = State.Idle
        }
    }

    /** Forgets a problem that was shown (the user has left the gallery). */
    fun clearProblem() {
        if (mutableState.value is State.Failed) mutableState.value = State.Idle
    }
}
