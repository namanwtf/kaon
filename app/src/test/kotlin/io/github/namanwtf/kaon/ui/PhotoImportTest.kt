package io.github.namanwtf.kaon.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import io.github.namanwtf.kaon.keyboard.theme.PhotoThemeStore
import io.github.namanwtf.kaon.keyboard.theme.ThemeGallery
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.ui.state.PhotoImport
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Bringing in a photo outlives the screen that asked for it: a fold, a turn of the phone or Back while the photo is
 * processed still ends with the photo in use, and a cancelled import keeps nothing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PhotoImportTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: KaonPrefs

    @Before
    fun setUp() {
        context.getSharedPreferences(KaonPrefs.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        PhotoThemeStore.remove(context)
        prefs = KaonPrefs.from(context)
        PhotoImport.dispatcher = Dispatchers.IO
        PhotoImport.main = Dispatchers.Unconfined
    }

    @After
    fun tearDown() {
        PhotoImport.cancel()
        PhotoImport.clearProblem()
        PhotoThemeStore.remove(context)
    }

    private fun jpeg(): ByteArray {
        val bmp = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.rgb(200, 90, 40))
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    /** An import that waits for [gate] before it reads the picture, like a slow decode; [started] opens once it runs. */
    private fun slowImport(gate: CountDownLatch, started: CountDownLatch = CountDownLatch(1)): () -> PhotoThemeStore.Result {
        val bytes = jpeg()
        return {
            started.countDown()
            gate.await(10, TimeUnit.SECONDS)
            PhotoThemeStore.import({ ByteArrayInputStream(bytes) }, PhotoThemeStore.file(context))
        }
    }

    @Test
    fun anImportOutlivesTheScreenThatStartedItAndIsUsed() {
        val gate = CountDownLatch(1)
        prefs.keyboardTheme = "sage"
        // the screen's own scope (what a fold or Back ends)
        val screen = CoroutineScope(Job())
        var job: Job? = null
        screen.launch { job = PhotoImport.start(context, prefs, slowImport(gate)) }
        runBlocking { screen.coroutineContext[Job]!!.children.forEach { it.join() } }
        assertTrue(PhotoImport.busy)
        screen.cancel()
        gate.countDown()
        runBlocking { job!!.join() }
        assertTrue(PhotoThemeStore.exists(context), "the photo was stored")
        assertEquals(ThemeGallery.PHOTO, prefs.keyboardTheme, "and is in use: nothing unused is left behind")
        assertEquals(PhotoImport.State.Idle, PhotoImport.state.value)
    }

    @Test
    fun aCancelledImportKeepsNothing() {
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        prefs.keyboardTheme = "rose"
        val job = PhotoImport.start(context, prefs, slowImport(gate, started))
        // cancelled while the picture is being read: the work goes on to its end and writes the file
        assertTrue(started.await(10, TimeUnit.SECONDS), "the import is under way")
        PhotoImport.cancel()
        assertFalse(PhotoImport.busy)
        gate.countDown()
        runBlocking { job.join() }
        assertFalse(PhotoThemeStore.exists(context), "the copy written after the cancel is deleted")
        assertEquals("rose", prefs.keyboardTheme)
    }

    @Test
    fun aPickerThatCannotOpenLeavesNothingWaitingForIt() {
        val opened = PhotoImport.pick { throw android.content.ActivityNotFoundException("no picker") }
        assertFalse(opened)
        assertFalse(PhotoImport.picking, "nothing is being picked")
        assertFalse(PhotoImport.busy, "so a photo left unused can still be tidied away")
        assertEquals(PhotoImport.State.Failed(io.github.namanwtf.kaon.R.string.ui_th_photo_no_picker), PhotoImport.state.value)
        // a picker that opens is waited for
        assertTrue(PhotoImport.pick { })
        assertTrue(PhotoImport.picking)
        PhotoImport.picking = false
    }

    @Test
    fun aPictureThatCannotBeReadIsSaidAndNothingChanges() {
        prefs.keyboardTheme = "rose"
        val job = PhotoImport.start(context, prefs) { PhotoThemeStore.import({ ByteArrayInputStream(ByteArray(10)) }, PhotoThemeStore.file(context)) }
        runBlocking { job.join() }
        assertEquals(PhotoImport.State.Failed(io.github.namanwtf.kaon.R.string.ui_th_photo_unreadable), PhotoImport.state.value)
        assertEquals("rose", prefs.keyboardTheme)
        assertFalse(PhotoThemeStore.exists(context))
    }
}
