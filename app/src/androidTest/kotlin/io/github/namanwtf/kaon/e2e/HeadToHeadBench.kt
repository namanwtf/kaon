package io.github.namanwtf.kaon.e2e

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.graphics.PointF
import android.graphics.Rect
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import io.github.namanwtf.kaon.settings.KaonPrefs
import io.github.namanwtf.kaon.testing.EditorTestActivity
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The head-to-head keyboard bench (.github/workflows/bench-keyboards.yml, docs/BENCHMARK.md "Head-to-head (emulator)"):
 * drives ANY installed keyboard as a black box, the same way for every keyboard, and logs what it measures as lines
 * "KaonH2H <metric> <value>" (logcat tag KaonH2H) that the workflow collects. Skipped unless the instrumentation argument
 * kaonH2HPackage names the keyboard's package. Nothing of the other keyboards is read or copied: the harness only taps the
 * screen, reads the text field, and reads the suggestion strip through the accessibility tree where the keyboard exposes it.
 *
 *  1. Calibration: the letter keys come from the accessibility tree where the keyboard names them (each checked by a tap),
 *     otherwise from taps: up from the bottom of the keyboard window (above the navigation bar) to the third letter row,
 *     then along each row from its middle outwards; the field shows which letter each tap typed. This gives every letter
 *     key's centre, the key pitch and the row pitch. Nothing is assumed about the layout's geometry.
 *  2. The strip (20 sentences) and keystroke savings (20 more), typed without noise before anything else: the strip's words
 *     after every key (next word, completion), and an ideal user who taps the word as soon as the strip shows it. Not
 *     measurable where the strip exposes no text.
 *  3. Typing: 50 sentences without noise and 50 new ones per noise level, typed with taps at the letter centres plus the
 *     same seeded Gaussian noise as the JVM bench, scaled to this keyboard's key pitch and row pitch (n1: sd 0.19 key widths
 *     across, 0.15 row heights down; n2: 1.5 times that; n3: n1 plus 0.21 row heights down, the 1.86 mm thumb offset on an
 *     8.8 mm row). A space follows every word, so the keyboard's auto-correct (as shipped: default settings) runs on every
 *     word. Committed text is compared word by word. Every part has its own sentences ([PARTS]), 240 in all
 *     (androidTest assets bench/h2h_sentences_en.txt), so a keyboard that learns has not seen a part's text before it.
 *  4. Swipe (argument kaonH2HSwipe=true, Kaon only for now): a stroke through the letter centres of 60 words.
 *  5. Latency: from the finger going down (a 30 ms tap) to the field showing the letter, per letter, in the clean pass.
 */
@RunWith(AndroidJUnit4::class)
class HeadToHeadBench {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val device = UiDevice.getInstance(instrumentation)
    // the same flags UiDevice uses, so the two never reconnect the shared UiAutomation back and forth
    private val automation = instrumentation.getUiAutomation(Configurator.getInstance().uiAutomationFlags)
    private val touch = TouchInjector(automation)
    private var scenario: ActivityScenario<EditorTestActivity>? = null

    /**
     * A sentence left wrong, in the job's logcat artifact only: what was meant, the letters typed and what the field holds. The
     * line does not start with "KaonH2H " and a metric, so the collector never reads it.
     */
    private fun detail(id: String, kind: String, want: List<String>, typed: List<String>, got: List<String>) {
        Log.i("KaonH2H", "detail $id $kind want=${want.joinToString(" ")} | typed=${typed.joinToString(" ")} | got=${got.joinToString(" ")}")
    }

    private fun out(metric: String, value: Any) {
        val line = "KaonH2H $metric $value"
        Log.i("KaonH2H", line)
        println(line)
    }

    @After fun close() {
        scenario?.close()
    }

    @Test fun headToHead() {
        val pkg = args.getString("kaonH2HPackage")
        assumeTrue("head-to-head bench: pass -e kaonH2HPackage <package>", !pkg.isNullOrEmpty())
        val sentences = instrumentation.context.assets.open("bench/h2h_sentences_en.txt").bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        val info = automation.serviceInfo
        if (info.flags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS == 0) {
            automation.serviceInfo = info.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        }

        if (pkg == instrumentation.targetContext.packageName) {
            KaonPrefs.from(instrumentation.targetContext).resetAll() // Kaon's defaults, like every other keyboard's
            if (args.getString("kaonH2HSwipe") == "true") KaonPrefs.from(instrumentation.targetContext).swipeTyping = true
        }
        val ime = selectKeyboard(pkg!!)
        out("ime", ime)
        open()
        val cal = calibrate() ?: run {
            out("calibration", "failed")
            return
        }
        out("calibration.letters", cal.centres.size)
        out("calibration.key_pitch_px", "%.1f".format(cal.pitchX))
        out("calibration.row_pitch_px", "%.1f".format(cal.pitchY))
        out("density", instrumentation.targetContext.resources.displayMetrics.density)

        fun part(name: String): List<String> = PARTS.getValue(name).let { r -> sentences.subList(r.first, r.last + 1) }
        if (args.getString("kaonH2HSwipe") == "true") {
            guarded("swipe") { swipePass(cal, part("strip") + part("savings")) }
            out("done", 1)
            return
        }
        // every part types its own sentences, the strip first: keyboards that learn from what is typed have seen none of
        // a part's text before it
        guarded("strip") { stripPass(cal, part("strip")) }
        guarded("ksr") { savingsPass(cal, part("savings")) }
        guarded("clean") { typingPass("clean", cal, part("clean"), null) }
        for ((id, scale, offset) in listOf(Triple("n1", 1.0, 0.0), Triple("n2", 1.5, 0.0), Triple("n3", 1.0, 0.21))) {
            guarded(id) { typingPass(id, cal, part(id), Noise(0.19 * scale * cal.pitchX, 0.15 * scale * cal.pitchY, offset * cal.pitchY)) }
        }
        out("done", 1)
    }

    /** Runs one part; a failure is logged and the next part still runs (the collector then marks the keyboard partial). */
    private fun guarded(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            out("error.$name", (e.javaClass.simpleName + ": " + e.message).replace(Regex("\\s+"), "_").take(200))
            runCatching { clear() }
        }
    }

    companion object {
        /** Which of the 240 sentences each part types (all different). */
        val PARTS = mapOf(
            "strip" to 0..19, "savings" to 20..39, "clean" to 40..89, "n1" to 90..139, "n2" to 140..189, "n3" to 190..239,
        )
    }

    // ---- the keyboard and the field --------------------------------------------------------------------------------------

    private fun selectKeyboard(pkg: String): String {
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
        val id = Waits.poll("an input method of $pkg", Waits.SLOW_TIMEOUT_MS) {
            device.executeShellCommand("ime list -a -s").lines().map { it.trim() }.firstOrNull { it.startsWith("$pkg/") }
        }
        Waits.until("$id enabled and selected", Waits.SLOW_TIMEOUT_MS) {
            device.executeShellCommand("ime enable $id")
            device.executeShellCommand("ime set $id")
            ImeRule.defaultIme(instrumentation.targetContext)?.startsWith("$pkg/") == true
        }
        return id
    }

    private fun open() {
        val type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE // a chat app's message field
        val intent = Intent(ApplicationProvider.getApplicationContext(), EditorTestActivity::class.java)
            .putExtra(EditorTestActivity.EXTRA_INPUT_TYPE, type)
        scenario = ActivityScenario.launch(intent)
        Waits.poll("the keyboard window", Waits.SLOW_TIMEOUT_MS) { imeBounds()?.takeIf { it.height() > 200 } }
        scenario!!.onActivity {
            it.editor.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    fieldText.set(s?.toString().orEmpty())
                    fieldChangedAt.set(SystemClock.uptimeMillis())
                }
            })
            fieldText.set(it.editor.text.toString())
        }
        SystemClock.sleep(1500) // first-show animations
    }

    /**
     * The field's text and when it last changed, kept by a text watcher, so that waiting for a key's letter does not ask the
     * app's main thread over and over. (The test field lives in Kaon's debug app, so Kaon's keyboard shares that main
     * thread; polling it would slow Kaon down and no other keyboard.)
     */
    private val fieldText = AtomicReference("")
    private val fieldChangedAt = AtomicLong(0)

    private fun text(): String = fieldText.get()

    private fun clear() {
        scenario!!.onActivity { it.editor.setText("") }
        SystemClock.sleep(250)
    }

    private fun imeWindow(): AccessibilityWindowInfo? = automation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

    private fun imeBounds(): Rect? = imeWindow()?.let { w -> Rect().also { w.getBoundsInScreen(it) } }

    /** How taps reach the screen: injected through UiAutomation, by UiDevice, or by the shell's `input tap` (see [pickTapper]). */
    private var tapper = "inject"

    private fun tap(x: Float, y: Float) {
        when (tapper) {
            "inject" -> touch.tap(x, y)
            "uidevice" -> device.click(x.toInt(), y.toInt())
            else -> device.executeShellCommand("input tap ${x.toInt()} ${y.toInt()}")
        }
    }

    /**
     * Finds a way of tapping that reaches the keyboard: tries each on a point in the middle of the keyboard window and keeps the
     * first that changes the field. Logs what the system says about the input method, for when none does.
     */
    private fun pickTapper(b: Rect) {
        scenario!!.onActivity { it.editor.setText("probe") }
        out("diag.read_back", text().ifEmpty { "-" })
        val x = b.left + b.width() * 0.45f
        val y = b.top + b.height() * 0.62f
        for (way in listOf("inject", "uidevice", "shell")) {
            tapper = way
            clear()
            tap(x, y)
            SystemClock.sleep(700)
            val t = text()
            out("diag.tap_$way", t.ifEmpty { "-" }.replace(' ', '_'))
            if (t.isNotEmpty()) {
                out("tapper", way)
                clear()
                // the same tap again, several times, as the calibration will do it (a keyboard that answers only the first
                // tap after the field was cleared shows here)
                val again = (1..3).map { probe(x, y).ifEmpty { "-" } }
                out("diag.again", again.joinToString(","))
                val typedOn = StringBuilder()
                clear()
                repeat(3) { tap(x, y); SystemClock.sleep(400); typedOn.append(text().ifEmpty { "-" }).append(',') }
                out("diag.without_clearing", typedOn.toString().replace(' ', '_'))
                clear()
                SystemClock.sleep(600)
                touch.hold(x, y, 80)
                SystemClock.sleep(600)
                out("diag.slow_tap_after_pause", text().ifEmpty { "-" })
                clear()
                return
            }
        }
        tapper = "inject"
        val ims = device.executeShellCommand("dumpsys input_method").lines()
            .filter { l -> listOf("mCurFocusedWindow", "mServedView", "mInputShown", "mCurClient", "mIsInputViewShown", "mWindowVisible", "mDecorViewVisible").any { it in l } }
            .take(8).joinToString(" | ") { it.trim().take(160) }
        out("diag.input_method", ims.ifEmpty { "-" })
    }

    /**
     * Taps and waits until the field's text differs from [before]; returns the milliseconds from the finger going down to
     * the field changing (the tap itself holds the finger down for [TouchInjector.TAP_MS]), or -1.
     */
    private fun tapAndWait(x: Float, y: Float, before: String, timeoutMs: Long = 600): Long {
        val down = SystemClock.uptimeMillis()
        tap(x, y)
        while (SystemClock.uptimeMillis() - down < timeoutMs) {
            if (text() != before) return (fieldChangedAt.get() - down).coerceAtLeast(0)
            SystemClock.sleep(2)
        }
        return -1
    }

    // ---- calibration ------------------------------------------------------------------------------------------------------

    class Calibration(val centres: Map<Char, PointF>, val space: PointF, val pitchX: Float, val pitchY: Float, val lettersTop: Float)

    private fun probe(x: Float, y: Float): String {
        clear()
        tapAndWait(x, y, "")
        SystemClock.sleep(120)
        return text().lowercase()
    }

    private fun isLetter(t: String) = t.length == 1 && t[0] in 'a'..'z'

    /** Single-letter keys the keyboard exposes in the accessibility tree (key centres), if it does. */
    private fun treeLetters(top: Float, bottom: Float): Map<Char, PointF> {
        val root = imeWindow()?.root ?: return emptyMap()
        val found = HashMap<Char, PointF>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue += root
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val label = (n.text ?: n.contentDescription)?.toString()?.trim()?.lowercase().orEmpty()
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (isLetter(label) && n.isVisibleToUser && r.width() > 0 && r.exactCenterY() in top..bottom) found.putIfAbsent(label[0], PointF(r.exactCenterX(), r.exactCenterY()))
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue += it }
        }
        return found
    }

    /**
     * Fills in letters the tree or the scan missed from their neighbours on the QWERTY row (between the two, or one key
     * pitch beside the one there is), each kept only when a tap there types it.
     */
    private fun complete(found: Map<Char, PointF>): Map<Char, PointF> {
        val res = HashMap(found)
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        for (row in rows) {
            val present = row.filter { it in res }
            if (present.length < 2) continue
            val first = res.getValue(present.first())
            val last = res.getValue(present.last())
            val pitch = (last.x - first.x) / (row.indexOf(present.last()) - row.indexOf(present.first()))
            for ((i, c) in row.withIndex()) {
                if (c in res) continue
                val left = row.substring(0, i).lastOrNull { it in res }
                val right = row.substring(i + 1).firstOrNull { it in res }
                val guess = when {
                    left != null -> res.getValue(left).let { PointF(it.x + pitch * (i - row.indexOf(left)), it.y) }
                    right != null -> res.getValue(right).let { PointF(it.x - pitch * (row.indexOf(right) - i), it.y) }
                    else -> continue
                }
                if (probe(guess.x, guess.y) == c.toString()) res[c] = guess
            }
        }
        if (res.size > found.size) out("calibration.completed", (res.keys - found.keys).sorted().joinToString(""))
        return res
    }

    /** Groups key centres into rows (top to bottom) by their height on the screen. */
    private fun rowsOf(centres: Map<Char, PointF>, gap: Float): List<List<PointF>> {
        val rows = ArrayList<MutableList<PointF>>()
        for (p in centres.values.sortedBy { it.y }) {
            if (rows.isEmpty() || p.y - rows.last().last().y > gap) rows += ArrayList<PointF>()
            rows.last() += p
        }
        return rows
    }

    private fun calibrate(): Calibration? {
        val b = imeBounds() ?: return null
        val dm = instrumentation.targetContext.resources.displayMetrics
        val screenH = device.displayHeight.toFloat()
        out("calibration.window", "${b.left},${b.top},${b.right},${b.bottom}")
        out("calibration.screen", "${device.displayWidth}x${device.displayHeight}")
        // the letter keys are in the window's lower part and, on a phone held upright, in the screen's lower half
        pickTapper(b)
        val top = maxOf(b.top.toFloat(), screenH * 0.4f)
        // never tap the navigation bar (its home button is in the middle of the bottom edge): the keyboard window may
        // reach behind it
        val nav = AtomicReference(0)
        scenario!!.onActivity { a ->
            a.window.decorView.rootWindowInsets?.let { nav.set(it.getInsets(WindowInsets.Type.navigationBars()).bottom) }
        }
        out("calibration.nav_bar_px", nav.get())
        val bottom = minOf(b.bottom.toFloat(), screenH - nav.get()) - 2f
        var centres: Map<Char, PointF>? = null
        var method = "scan"

        // 1. keys the accessibility tree names, each checked by tapping it
        val tree = treeLetters(top, bottom)
        out("calibration.tree_letters", tree.size)
        if (tree.size >= 24) {
            val ok = tree.count { (c, p) -> probe(p.x, p.y) == c.toString() }
            out("calibration.tree_verified", ok)
            if (ok >= tree.size - 2) { centres = tree; method = "tree" }
        }

        // 2. otherwise taps: up from the bottom in the middle of the window to the third letter row, never higher (so never
        //    on the strip and its buttons), then across each letter row
        if (centres == null) {
            val step = maxOf(10f, 6f * dm.density)
            val x0 = b.left + b.width() * 0.45f
            val rows = ArrayList<MutableList<Float>>()
            val trace = StringBuilder()
            var inRow = false
            var lastLetter = ""
            var y = bottom - step / 2
            while (y > top) {
                val t = probe(x0, y)
                trace.append("${y.toInt()}:${t.ifEmpty { "-" }.replace(' ', '_')} ")
                if (isLetter(t)) {
                    // a new row starts after a gap or where another letter answers (rows can touch)
                    if (!inRow || t != lastLetter) {
                        if (rows.size == 3) break
                        rows += ArrayList<Float>()
                    }
                    rows.last() += y
                    inRow = true
                    lastLetter = t
                } else {
                    if (inRow && rows.size >= 3) break
                    inRow = false
                }
                y -= step
            }
            out("calibration.vertical", trace.toString().trim())
            if (rows.size < 3) return null
            val rowYs = rows.take(3).map { it.average().toFloat() }.sorted() // top to bottom
            val hits = HashMap<Char, MutableList<PointF>>()
            // each letter row from the middle outwards, until two taps in a row type no letter (the row's end, shift or
            // delete: pressed at most twice, so shift ends as it was), never further
            fun walk(y: Float, dir: Int): String {
                val seen = StringBuilder()
                var x = x0
                var misses = 0
                while (misses < 2) {
                    x += dir * step
                    if (x <= b.left + 1 || x >= b.right - 1) break
                    val t = probe(x, y)
                    if (isLetter(t)) {
                        misses = 0
                        hits.getOrPut(t[0]) { ArrayList() } += PointF(x, y)
                        if (seen.lastOrNull() != t[0]) seen.append(t[0])
                    } else {
                        misses++
                    }
                }
                return seen.toString()
            }
            for ((i, y) in rowYs.withIndex()) {
                probe(x0, y).takeIf { isLetter(it) }?.let { hits.getOrPut(it[0]) { ArrayList() } += PointF(x0, y) }
                val left = walk(y, -1)
                val right = walk(y, 1)
                out("calibration.row$i", left.reversed() + "|" + right)
            }
            centres = hits.mapValues { (_, ps) -> PointF(ps.map { it.x }.average().toFloat(), ps[0].y) }
        }
        out("calibration.method", method)
        centres = complete(centres)
        out("calibration.found", centres.keys.sorted().joinToString(""))
        if (centres.size < 26) {
            out("calibration.found", centres.keys.sorted().joinToString(""))
            return null
        }
        val rows = rowsOf(centres, gap = 8f * dm.density).filter { it.size >= 5 }
        if (rows.size < 3) return null
        val rowYs = rows.take(3).map { r -> r.map { it.y }.average().toFloat() }
        val pitchX = rows.flatMap { r -> r.map { it.x }.sorted().zipWithNext { a, c -> c - a } }.sorted().let { it[it.size / 2] }
        val pitchY = (rowYs[2] - rowYs[0]) / 2f
        // the space bar: below the last letter row, in the middle
        var space: PointF? = null
        for (k in 1..6) {
            val p = PointF(b.left + b.width() * 0.5f, rowYs[2] + pitchY * (0.5f + 0.2f * k))
            if (p.y >= bottom) break
            if (probe(p.x, p.y) == " ") { space = p; break }
        }
        clear()
        // capitals locked by the calibration would change what auto-correct does: checked, reported
        tapAndWait(centres.getValue('a').x, centres.getValue('a').y, "")
        tapAndWait(centres.getValue('a').x, centres.getValue('a').y, text())
        SystemClock.sleep(150)
        out("calibration.case_check", text().ifEmpty { "-" })
        clear()
        return Calibration(centres, space ?: return null, pitchX, pitchY, rowYs[0] - pitchY / 2f)
    }

    // ---- typing -------------------------------------------------------------------------------------------------------

    class Noise(val sdX: Double, val sdY: Double, val down: Double)

    private fun nearest(cal: Calibration, x: Float, y: Float): Char = cal.centres.minBy { (_, p) -> hypot(p.x - x, p.y - y) }.key

    private fun words(s: String) = s.lowercase().split(Regex("\\s+")).map { it.trim { c -> !c.isLetter() } }.filter { it.isNotEmpty() }

    private fun typingPass(id: String, cal: Calibration, sentences: List<String>, noise: Noise?) {
        val rnd = Random(20261207L + id.hashCode())
        var n = 0
        var typedWrong = 0
        var committedWrong = 0
        var fixed = 0
        var broken = 0
        var typedRight = 0
        var unaligned = 0
        var guessed = 0
        val latencies = ArrayList<Long>()
        for (s in sentences) {
            clear()
            val typedWords = ArrayList<String>()
            val cur = StringBuilder()
            for (c in "$s ") {
                val before = text()
                if (c == ' ') {
                    tapAndWait(cal.space.x, cal.space.y, before)
                    typedWords += cur.toString(); cur.setLength(0)
                    continue
                }
                val p = cal.centres[c] ?: continue
                var x = p.x
                var y = p.y
                if (noise != null) {
                    // as in the JVM bench, a tap that would land off the letter keys (shift, delete, the space row, the edge)
                    // is drawn again: within half a key of the nearest letter's centre
                    for (attempt in 0 until 50) {
                        x = p.x + (rnd.nextGaussian() * noise.sdX).toFloat()
                        y = p.y + (rnd.nextGaussian() * noise.sdY + noise.down).toFloat()
                        val q = cal.centres.getValue(nearest(cal, x, y))
                        if (abs(q.x - x) <= cal.pitchX * 0.55f && abs(q.y - y) <= cal.pitchY * 0.55f) break
                        x = p.x; y = p.y
                    }
                }
                val ms = tapAndWait(x, y, before)
                if (noise == null && ms >= 0) latencies += ms
                // the letter the keyboard actually typed: the one the field gained (keyboards change a word at the space,
                // not while it is typed); the nearest key centre only when the field changed some other way
                val now = text()
                if (now.length == before.length + 1 && now.startsWith(before) && now.last().isLetter()) {
                    cur.append(now.last().lowercaseChar())
                } else {
                    cur.append(nearest(cal, x, y))
                    guessed++
                }
            }
            SystemClock.sleep(300)
            val want = words(s)
            val got = words(text())
            if (got.size != want.size) {
                detail(id, "unaligned", want, typedWords, got)
                unaligned++; n += want.size; committedWrong += want.size; typedWrong += want.size
                continue
            }
            if (noise != null && want.indices.any { got[it] != want[it] }) detail(id, "wrong", want, typedWords, got)
            for (j in want.indices) {
                n++
                val okTyped = typedWords[j] == want[j]
                val okOut = got[j] == want[j]
                if (okTyped) typedRight++ else typedWrong++
                if (!okOut) committedWrong++
                if (!okTyped && okOut) fixed++
                if (okTyped && !okOut) broken++
            }
        }
        out("$id.words", n)
        out("$id.wer_before", "%.2f".format(100.0 * typedWrong / n.coerceAtLeast(1)))
        out("$id.wer_after", "%.2f".format(100.0 * committedWrong / n.coerceAtLeast(1)))
        out("$id.fixed", "%.2f".format(100.0 * fixed / typedWrong.coerceAtLeast(1)))
        out("$id.false_corr", "%.2f".format(100.0 * broken / typedRight.coerceAtLeast(1)))
        out("$id.unaligned", unaligned)
        out("$id.letters_guessed", guessed)
        if (latencies.isNotEmpty()) {
            latencies.sort()
            out("latency.tap_to_text_ms_p50", latencies[latencies.size / 2])
            out("latency.tap_to_text_ms_p95", latencies[(latencies.size * 95) / 100])
        }
    }

    // ---- the strip ----------------------------------------------------------------------------------------------------

    private class Shown(val text: String, val bounds: Rect)

    /** Words the keyboard's window shows above its letter keys, as the accessibility tree gives them. */
    private fun strip(cal: Calibration): List<Shown> {
        val root = imeWindow()?.root ?: return emptyList()
        val found = ArrayList<Shown>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue += root
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            // a label may name its role first ("Suggestion: word"): the word is what follows the last colon
            val label = (n.text ?: n.contentDescription)?.toString()?.substringAfterLast(": ")?.trim().orEmpty()
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (label.isNotEmpty() && n.isVisibleToUser && r.bottom <= cal.lettersTop + 2 && r.width() > 0 && label.any { it.isLetter() } && label.length <= 30) found += Shown(label, r)
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue += it }
        }
        return found
    }

    private fun stripPass(cal: Calibration, sentences: List<String>) {
        var any = false
        var nextN = 0
        var nextTop3 = 0
        var shownTotal = 0
        val compN = IntArray(4)
        val compTop3 = IntArray(4)
        for (s in sentences) {
            clear()
            val ws = s.split(' ')
            for ((wi, w) in ws.withIndex()) {
                val shownBefore = strip(cal).map { it.text.lowercase() }
                if (shownBefore.isNotEmpty()) any = true
                shownTotal += shownBefore.size
                nextN++
                if (w in shownBefore) nextTop3++
                for ((k, c) in w.withIndex()) {
                    val p = cal.centres[c] ?: continue
                    tapAndWait(p.x, p.y, text())
                    SystemClock.sleep(120)
                    if (k + 1 in 1..3 && k + 1 < w.length) {
                        val shown = strip(cal).map { it.text.lowercase() }
                        if (shown.isNotEmpty()) any = true
                        compN[k + 1]++
                        if (w in shown) compTop3[k + 1]++
                    }
                }
                tapAndWait(cal.space.x, cal.space.y, text())
                SystemClock.sleep(120)
                if (wi == ws.size - 1) break
            }
        }
        if (!any) {
            out("strip", "not_measurable")
            return
        }
        out("strip.nextword_top3", "%.2f".format(100.0 * nextTop3 / nextN.coerceAtLeast(1)))
        for (k in 1..3) out("strip.complete_k${k}_top3", "%.2f".format(100.0 * compTop3[k] / compN[k].coerceAtLeast(1)))
        out("strip.positions", nextN)
        out("strip.words_shown_avg", "%.2f".format(shownTotal.toDouble() / nextN.coerceAtLeast(1)))
    }

    private fun savingsPass(cal: Calibration, sentences: List<String>) {
        var full = 0
        var used = 0
        var differs = 0
        var any = false
        for (s in sentences) {
            clear()
            full += s.length
            val ws = s.split(' ')
            for ((wi, w) in ws.withIndex()) {
                var k = 0
                var picked = false
                while (k <= w.length) {
                    val shown = strip(cal)
                    if (shown.isNotEmpty()) any = true
                    val hit = shown.firstOrNull { it.text.equals(w, ignoreCase = true) && !(k == w.length) }
                    if (hit != null && k < w.length) {
                        tapAndWait(hit.bounds.exactCenterX(), hit.bounds.exactCenterY(), text())
                        SystemClock.sleep(150)
                        used++
                        picked = true
                        break
                    }
                    if (k == w.length) break
                    val p = cal.centres[w[k]] ?: break
                    tapAndWait(p.x, p.y, text())
                    SystemClock.sleep(100)
                    used++
                    k++
                }
                if (wi < ws.size - 1) {
                    // the word's space: typed, unless the tapped suggestion brought one
                    if (!(picked && text().endsWith(" "))) {
                        tapAndWait(cal.space.x, cal.space.y, text())
                        SystemClock.sleep(100)
                        used++
                    }
                }
            }
            if (words(text()) != words(s)) differs++
        }
        if (!any) {
            out("ksr", "not_measurable")
            return
        }
        out("ksr", "%.2f".format(100.0 * (full - used) / full.coerceAtLeast(1)))
        out("ksr.text_differs", differs)
    }

    // ---- swipe --------------------------------------------------------------------------------------------------------

    private fun swipePass(cal: Calibration, sentences: List<String>) {
        val list = sentences.flatMap { it.split(' ') }.filter { it.length >= 3 && it.toSet().size >= 2 }.distinct().take(60)
        val rnd = Random(20261207L)
        var n = 0
        var right = 0
        for (w in list) {
            clear()
            val pts = ArrayList<PointF>()
            for (c in w) {
                val p = cal.centres[c] ?: continue
                val q = PointF(p.x + (rnd.nextGaussian() * 0.18 * cal.pitchX).toFloat(), p.y + (rnd.nextGaussian() * 0.18 * cal.pitchY).toFloat())
                if (pts.isEmpty() || hypot(pts.last().x - q.x, pts.last().y - q.y) > 1f) pts += q
            }
            if (pts.size < 2) continue
            touch.stroke(pts, stepPx = cal.pitchX / 6f)
            val t0 = SystemClock.uptimeMillis()
            while (SystemClock.uptimeMillis() - t0 < 1500 && text().isBlank()) SystemClock.sleep(10)
            SystemClock.sleep(150)
            n++
            if (words(text()).firstOrNull() == w) right++
        }
        out("swipe.words", n)
        out("swipe.top1", "%.2f".format(100.0 * right / n.coerceAtLeast(1)))
    }

}
