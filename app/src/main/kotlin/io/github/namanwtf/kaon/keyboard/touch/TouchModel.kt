package io.github.namanwtf.kaon.keyboard.touch

import java.util.Locale

/**
 * Where this user's taps land on each letter key, learned on the phone only ("Learn how you type"). One [Profile] per layout,
 * arrangement of its keys (whole or split, the key set) and keyboard width, because the folded outer screen and the unfolded
 * inner screen are typed on with different thumbs and keys of a different size, and so is a phone turned sideways or a keyboard
 * split in two halves.
 *
 * For each letter key a profile keeps how far from the key's centre the taps fall (in key widths and key heights, so a profile
 * does not depend on pixels) and how widely they spread, as a running average that forgets: after [MAX_WEIGHT] taps on a key
 * each new tap moves the average by about 1/[MAX_WEIGHT] of the difference, and a profile not used for [HALF_LIFE_DAYS] days counts
 * half as much. All the keys of a profile together also keep one average, so a thumb that lands low on every key is learned
 * quickly, before each key has enough taps of its own.
 *
 * What is stored: per profile its name (layout id, key arrangement and width class, for example
 * `en_qwerty|full.1a2b3c4d|w416`), the day it was last used, how many taps it learned from, and per letter key six numbers
 * (keyed by its label, or "label#id" for the right-hand copy of a key on both halves), the keys in alphabetical order, and with
 * "Learn where you swipe" the same six numbers for the swipes' offset from the keys of the words kept ([SWIPE_LABEL],
 * [learnSwipe]; a label no key has, so the taps never read it). No text, no order of taps or of keys, no time of day. The file is [serialize]'s text, at most a few tens of kilobytes.
 *
 * At most [MAX_PROFILES] profiles are kept; when another is needed, the one used longest ago goes (asking for a profile with
 * [find] or [profile] counts as using it).
 *
 * The keyboard learns and reads on the main thread; [TouchModelStore] serializes on its saving thread. The methods that change
 * the profiles or read them whole are synchronized ([serialize] only while it copies the numbers); the keyboard's reads of one
 * profile's numbers are not (a number read while another tap is learned is merely one tap old).
 */
class TouchModel(private val clock: Clock = Clock { System.currentTimeMillis() / MILLIS_PER_DAY }) {
    /** Today's day number (days since the epoch). A plain interface, so asking it allocates nothing (no boxed Long). */
    fun interface Clock {
        fun day(): Long
    }

    /** The statistics of one layout on one keyboard width. Slot [GLOBAL] is all keys together. */
    class Profile internal constructor(val name: String, var lastDay: Long) {
        internal val labels = arrayOfNulls<String>(MAX_KEYS)
        internal val weight = FloatArray(MAX_KEYS + 1)
        internal val meanX = FloatArray(MAX_KEYS + 1)
        internal val meanY = FloatArray(MAX_KEYS + 1)
        internal val varX = FloatArray(MAX_KEYS + 1)
        internal val varY = FloatArray(MAX_KEYS + 1)
        internal var keys = 0

        /** Taps learned from, not decayed and not capped (the settings show it). */
        var taps = 0L
            internal set

        /** Changes every time something is learned, so a reader can tell its cached numbers are stale. */
        var version = 0L
            internal set

        /** The slot of the key labelled [label], or -1 when this profile has none (yet). No allocation. */
        fun slotOf(label: String): Int {
            for (i in 0 until keys) if (labels[i] == label) return i
            return -1
        }

        /** The slot of [label], made if there is room; -1 when the profile is full. */
        internal fun slotFor(label: String): Int {
            val s = slotOf(label)
            if (s >= 0 || keys >= MAX_KEYS) return s
            labels[keys] = label
            return keys++
        }

        /** How many taps (decayed) the key in [slot] has taught; [GLOBAL] for all keys. */
        fun weightOf(slot: Int): Float = weight[slot]

        /**
         * The learned offset of the key in [slot] from its centre, in key widths ([horizontal]) or key heights: its own average
         * pulled towards the profile's average while it has few taps, and that pulled towards no offset while the profile has
         * few taps. Bounded by [MAX_OFFSET]. A [slot] of -1 (a key never typed on) gets the profile's average alone.
         */
        fun offset(slot: Int, horizontal: Boolean): Float {
            val gw = weight[GLOBAL]
            val gMean = if (horizontal) meanX[GLOBAL] else meanY[GLOBAL]
            val g = if (gw <= 0f) 0f else gMean * gw / (gw + GLOBAL_PRIOR)
            if (slot < 0) return g.coerceIn(-MAX_OFFSET, MAX_OFFSET)
            val w = weight[slot]
            val m = if (horizontal) meanX[slot] else meanY[slot]
            return ((w * m + KEY_PRIOR * g) / (w + KEY_PRIOR)).coerceIn(-MAX_OFFSET, MAX_OFFSET)
        }

        /** How widely the taps on the key in [slot] spread (standard deviation, key units), pulled towards the profile's and bounded. */
        fun spread(slot: Int, horizontal: Boolean): Float {
            val gw = weight[GLOBAL]
            val gVar = if (horizontal) varX[GLOBAL] else varY[GLOBAL]
            val prior = DEFAULT_SPREAD * DEFAULT_SPREAD
            val g = (gw * gVar + GLOBAL_PRIOR * prior) / (gw + GLOBAL_PRIOR)
            if (slot < 0) return Math.sqrt(g.toDouble()).toFloat().coerceIn(MIN_SPREAD, MAX_SPREAD)
            val w = weight[slot]
            val v = if (horizontal) varX[slot] else varY[slot]
            val s = (w * v + KEY_PRIOR * g) / (w + KEY_PRIOR)
            return Math.sqrt(s.toDouble()).toFloat().coerceIn(MIN_SPREAD, MAX_SPREAD)
        }

        /**
         * "Learn where you swipe": how far this user's swipes lie from the keys of the words kept, as a whole (key widths and row
         * pitches), pulled towards no offset while few swipes were learned ([SWIPE_PRIOR]) and bounded by [MAX_OFFSET]; 0 when
         * nothing was learned. Kept in the slot [SWIPE_LABEL], which no key has, so the taps' numbers never see it.
         */
        fun swipeOffset(horizontal: Boolean): Float {
            val s = slotOf(SWIPE_LABEL)
            if (s < 0) return 0f
            val w = weight[s]
            val m = if (horizontal) meanX[s] else meanY[s]
            return (w * m / (w + SWIPE_PRIOR)).coerceIn(-MAX_OFFSET, MAX_OFFSET)
        }

        internal fun add(slot: Int, dx: Float, dy: Float) {
            update(slot, dx, dy)
            update(GLOBAL, dx, dy)
            taps++
            version++
        }

        internal fun addSwipe(slot: Int, dx: Float, dy: Float) {
            update(slot, dx, dy)
            version++
        }

        /** A copy of the numbers, for writing them out without holding the model. */
        internal fun copy(): Profile {
            val c = Profile(name, lastDay)
            System.arraycopy(labels, 0, c.labels, 0, MAX_KEYS)
            System.arraycopy(weight, 0, c.weight, 0, MAX_KEYS + 1)
            System.arraycopy(meanX, 0, c.meanX, 0, MAX_KEYS + 1)
            System.arraycopy(meanY, 0, c.meanY, 0, MAX_KEYS + 1)
            System.arraycopy(varX, 0, c.varX, 0, MAX_KEYS + 1)
            System.arraycopy(varY, 0, c.varY, 0, MAX_KEYS + 1)
            c.keys = keys
            c.taps = taps
            return c
        }

        private fun update(slot: Int, dx: Float, dy: Float) {
            val w = minOf(weight[slot] + 1f, MAX_WEIGHT)
            weight[slot] = w
            val a = 1f / w
            val ex = dx - meanX[slot]
            val ey = dy - meanY[slot]
            meanX[slot] += a * ex
            meanY[slot] += a * ey
            varX[slot] = (1f - a) * (varX[slot] + a * ex * ex)
            varY[slot] = (1f - a) * (varY[slot] + a * ey * ey)
        }

        /** Counts what was learned as worth [factor] of itself (older data weighs less; the averages stay). */
        internal fun fade(factor: Float) {
            for (i in 0..MAX_KEYS) weight[i] *= factor
            version++
        }
    }

    /** In order of use: the least recently used first (an access-ordered map; a lookup moves an entry to the end, allocating nothing). */
    private val profiles = LinkedHashMap<String, Profile>(16, 0.75f, true)

    /** Changes with every change of the model (learning, reset, load), so the keyboard knows when to read it again. */
    @Volatile
    var version = 0L
        private set

    /** Profiles kept, most recently used last. */
    @get:Synchronized
    val profileNames: List<String> get() = profiles.keys.toList()

    @get:Synchronized
    val isEmpty: Boolean get() = profiles.isEmpty()

    /** How many taps everything learned comes from, over all profiles; for the settings. */
    @get:Synchronized
    val totalTaps: Long get() = profiles.values.sumOf { it.taps }

    /**
     * The profile called [name], or null when nothing was learned for it. Marks it used: today (older data fades first), and as
     * the most recently used profile, the last to be dropped.
     */
    @Synchronized
    fun find(name: String): Profile? {
        val p = profiles[name] ?: return null
        age(p)
        return p
    }

    /**
     * The profile called [name], made when missing (the least recently used one is dropped beyond [MAX_PROFILES]); marked used
     * as by [find]. No allocation when it exists.
     */
    @Synchronized
    fun profile(name: String): Profile {
        profiles[name]?.let {
            age(it)
            return it
        }
        val p = Profile(name, clock.day())
        profiles[name] = p
        while (profiles.size > MAX_PROFILES) profiles.remove(profiles.keys.first())
        version++
        return p
    }

    /**
     * One tap that was clearly meant for the key labelled [label]: [dx] and [dy] are where it landed relative to the key's
     * centre, in key widths and key heights. Taps further out than [MAX_SAMPLE] (a slide, a stray touch) teach nothing.
     */
    @Synchronized
    fun learn(profile: Profile, label: String, dx: Float, dy: Float) {
        if (!dx.isFinite() || !dy.isFinite() || Math.abs(dx) > MAX_SAMPLE || Math.abs(dy) > MAX_SAMPLE) return
        val slot = profile.slotFor(label)
        if (slot < 0) return
        profile.add(slot, dx, dy)
        version++
    }

    /**
     * One swipe kept as the word it was drawn for: [dx] and [dy] are the stroke's mean offset from the word's keys, in key widths
     * and row pitches ([io.github.namanwtf.kaon.swipe.SwipeHandOffset.measure]). Learned into [SWIPE_LABEL] only: the taps' own
     * averages, the profile's average and its tap count do not change. Further than [MAX_SAMPLE] teaches nothing.
     */
    @Synchronized
    fun learnSwipe(profile: Profile, dx: Float, dy: Float) {
        if (!dx.isFinite() || !dy.isFinite() || Math.abs(dx) > MAX_SAMPLE || Math.abs(dy) > MAX_SAMPLE) return
        val slot = profile.slotFor(SWIPE_LABEL)
        if (slot < 0) return
        profile.addSwipe(slot, dx, dy)
        version++
    }

    /** Forgets everything. */
    @Synchronized
    fun clear() {
        profiles.clear()
        version++
        clears++
    }

    /** How many times [clear] ran: taps kept from before a reset are not learned after it ([TouchKeys]). */
    @Volatile
    var clears = 0L
        private set

    private fun age(p: Profile) {
        val today = clock.day()
        val days = today - p.lastDay
        if (days > 0) {
            p.fade(Math.pow(0.5, days / HALF_LIFE_DAYS).toFloat())
            p.lastDay = today
            version++
        }
    }

    /**
     * The model as a small UTF-8 text file (see [load]). The numbers are copied under the lock and written out after it, so
     * the keyboard never waits for the formatting. The keys of a profile are written in alphabetical order, so the file does
     * not tell which letters were typed first.
     */
    fun serialize(): ByteArray = format(snapshot())

    /** The numbers of every profile as they are now, copied under the lock; [format] writes them out without it. */
    class Snapshot internal constructor(internal val profiles: List<Profile>)

    /** A copy of the numbers for [format] (a few kilobytes; the lock is held only while copying). */
    fun snapshot(): Snapshot = synchronized(this) { Snapshot(profiles.values.map { it.copy() }) }

    /**
     * Replaces the contents with what [serialize] wrote. Damaged lines are skipped and every number is brought back into its
     * bounds; a file without the header is refused with [IllegalArgumentException] and changes nothing.
     */
    @Synchronized
    fun load(bytes: ByteArray) {
        require(bytes.size <= MAX_FILE_BYTES) { "touch model file too large" }
        val lines = String(bytes, Charsets.UTF_8).lineSequence().iterator()
        require(lines.hasNext() && lines.next().trimEnd('\r') == HEADER) { "not a Kaon touch model" }
        profiles.clear()
        val today = clock.day()
        var p: Profile? = null
        val tapsUnknown = ArrayList<Profile>()
        while (lines.hasNext()) {
            val f = lines.next().trimEnd('\r').split('\t')
            try {
                when (f[0]) {
                    "P" -> p = if (f.size >= 3 && f[1].length in 1..MAX_NAME && profiles.size < MAX_PROFILES) {
                        Profile(f[1], f[2].toLong().coerceIn(today - MAX_AGE_DAYS, today)).also {
                            val taps = f.getOrNull(3)?.toLongOrNull()
                            if (taps != null) it.taps = taps.coerceIn(0L, MAX_TAPS) else tapsUnknown += it
                            profiles[it.name] = it
                        }
                    } else null
                    "G" -> if (p != null && f.size >= 6) read(p, GLOBAL, f, 1)
                    "K" -> if (p != null && f.size >= 7 && f[1].length in 1..MAX_LABEL) {
                        val slot = p.slotFor(f[1])
                        if (slot >= 0) read(p, slot, f, 2)
                    }
                }
            } catch (_: RuntimeException) {
                // a damaged line teaches nothing
            }
        }
        // a file of the first test builds kept no tap count: at least as many taps as the keys' weights hold were learned
        for (q in tapsUnknown) {
            var sum = 0.0
            for (i in 0 until q.keys) sum += q.weight[i]
            q.taps = Math.ceil(sum).toLong().coerceIn(0L, MAX_TAPS)
        }
        version++
    }

    private fun read(p: Profile, slot: Int, f: List<String>, from: Int) {
        val v = FloatArray(5) { f[from + it].toFloat() }
        if (v.any { !it.isFinite() }) return
        p.weight[slot] = v[0].coerceIn(0f, MAX_WEIGHT)
        p.meanX[slot] = v[1].coerceIn(-MAX_SAMPLE, MAX_SAMPLE)
        p.meanY[slot] = v[2].coerceIn(-MAX_SAMPLE, MAX_SAMPLE)
        p.varX[slot] = v[3].coerceIn(0f, MAX_SAMPLE * MAX_SAMPLE)
        p.varY[slot] = v[4].coerceIn(0f, MAX_SAMPLE * MAX_SAMPLE)
    }

    companion object {
        /** [snapshot] as the text of the file (see [load]). Needs no lock: the snapshot is the saver's own copy. */
        fun format(snapshot: Snapshot): ByteArray {
            val sb = StringBuilder()
            sb.append(HEADER).append('\n')
            for (p in snapshot.profiles) {
                sb.append("P\t").append(p.name).append('\t').append(p.lastDay).append('\t').append(p.taps).append('\n')
                sb.append("G\t").append(stats(p, GLOBAL)).append('\n')
                for (i in (0 until p.keys).sortedBy { p.labels[it] }) sb.append("K\t").append(p.labels[i]).append('\t').append(stats(p, i)).append('\n')
            }
            return sb.toString().toByteArray(Charsets.UTF_8)
        }

        private fun stats(p: Profile, i: Int): String =
            listOf(p.weight[i], p.meanX[i], p.meanY[i], p.varX[i], p.varY[i]).joinToString("\t") { String.format(Locale.ROOT, "%.4f", it) }

        const val HEADER = "KAON-TOUCH 1"
        private const val MILLIS_PER_DAY = 86_400_000L

        /** Letter keys per profile; a layout with more letter keys learns the first ones. */
        const val MAX_KEYS = 64
        internal const val GLOBAL = MAX_KEYS

        /**
         * Layouts, key arrangements and widths remembered; the least recently used goes first. A foldable alone can use eight
         * (two screens, upright and sideways, two languages); one-handed and split-screen widths add to it, and so do the key
         * arrangements of [TouchKeys.bind]'s variant (split or whole, the number row, an email or web address field's keys).
         */
        const val MAX_PROFILES = 24

        /** Past this many taps a key's average stops speeding up: it keeps adapting, slowly. */
        const val MAX_WEIGHT = 120f

        /** A key with this many taps trusts its own average half and the profile's half. */
        const val KEY_PRIOR = 12f

        /** The profile's average is trusted half after this many taps, and not at all before the first. */
        const val GLOBAL_PRIOR = 25f

        /** The furthest the centre of a key's taps is ever taken to be from the key's centre (key units). */
        const val MAX_OFFSET = 0.4f

        /** Taps further than this from the key's centre (key units) are not learned from. */
        const val MAX_SAMPLE = 1.0f

        const val DEFAULT_SPREAD = 0.22f
        const val MIN_SPREAD = 0.1f
        const val MAX_SPREAD = 0.45f

        /** The slot "Learn where you swipe" keeps its offset in: a label no key has (keys are one letter, or "label#id"). */
        const val SWIPE_LABEL = "~swipe"

        /** The swipe offset is trusted half after this many swipes, and not at all before the first. */
        const val SWIPE_PRIOR = 10f

        /** A profile left unused this long counts half. */
        const val HALF_LIFE_DAYS = 60.0
        private const val MAX_AGE_DAYS = 36_500L
        private const val MAX_NAME = 80
        /** A key's label, or "label#id" for the second copy of a key on a split keyboard ([TouchKeys.slotNameFor]). */
        private const val MAX_LABEL = 16
        private const val MAX_TAPS = 1_000_000_000L

        /** Far more than [serialize] ever writes (24 profiles of 64 keys is about 90 KB). */
        const val MAX_FILE_BYTES = 256 * 1024
    }
}
