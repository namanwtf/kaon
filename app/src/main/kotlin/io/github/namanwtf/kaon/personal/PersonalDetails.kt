package io.github.namanwtf.kaon.personal

/** One learned detail: its [kind], the [value] as the user writes it, how strongly it is used now ([weight], decayed) and [uses]. */
data class PersonalDetail(val kind: PersonalKind, val value: String, val weight: Float, val lastDay: Long, val uses: Int)

/**
 * The email addresses, phone numbers and postal addresses Kaon has learned, in memory. Pure (no Android, no files), so the rules
 * are tested on the JVM; [PersonalDetailsStore] keeps it on the disk, sealed.
 *
 *  - A value is learned only after it was seen [Config.learnThreshold] times ([observe]); until then it is in memory only and
 *    never in [serialize], so a typo or a one-off never reaches the disk. Only values [PersonalValues.clean] accepts, so nothing
 *    that looks like a secret.
 *  - Ranking ([offers]) is by use and recency: each use adds one to the weight, which halves every [Config.halfLifeDays] days
 *    without use, like the learned words; a weight that decays below [Config.minWeight] is forgotten.
 *  - At most [Config.maxPerKind] values of each kind (the weakest go first).
 *  - A likely typo of a learned value: a new value whose key is one or two character edits ([NEAR_EDITS]) from the key of a
 *    value of the same kind learned before it ("naman@gmial.com" next to "naman@gmail.com", a phone number one digit off) is
 *    learned only after [Config.nearThreshold] sightings (the extra sightings it needed do not count as uses), is never
 *    offered above a near value used more often ([offers]; at equal uses, the one learned first stays above), and never
 *    changes or replaces it: the two stay apart. So a typo learned first ("gmial" twice) gives way to the real address once
 *    that is used more, and a value the user really uses more is not held down by an older one. This rule does not depend
 *    on any setting: it is a protection the owner asked for, the one deliberate change from 0.1.10 with the typing-habit
 *    settings off.
 *
 * All public methods are synchronized.
 *
 * @param clock today's day number (days since the epoch); injectable for tests
 */
class PersonalDetails(
    val config: Config = Config(),
    private val clock: () -> Long = { System.currentTimeMillis() / MILLIS_PER_DAY },
) {
    data class Config(
        val learnThreshold: Int = 2,
        val nearThreshold: Int = 3,
        val maxPerKind: Int = 20,
        val maxPending: Int = 50,
        val halfLifeDays: Float = 120f,
        val minWeight: Float = 0.25f,
        val maxWeight: Float = 64f,
    )

    private class Entry(val kind: PersonalKind, var value: String, var weight: Float, var lastDay: Long, var uses: Int)
    private class Pending(var count: Int, var lastDay: Long)

    /** Keyed by kind code + [PersonalValues.key]. */
    private val entries = LinkedHashMap<String, Entry>()
    private val pending = HashMap<String, Pending>()

    /**
     * The user committed [raw] in a field of [kind] (left the field, or sent it). Returns true when what is stored changed (a
     * value was learned or used again), which is when it must be saved.
     */
    @Synchronized
    fun observe(kind: PersonalKind, raw: CharSequence): Boolean {
        val value = PersonalValues.clean(kind, raw) ?: return false
        val k = id(kind, value)
        val today = clock()
        entries[k]?.let { e ->
            touch(e, today)
            e.value = value // the spelling used last
            return true
        }
        val p = pending.getOrPut(k) { Pending(0, today) }
        if (today - p.lastDay > config.halfLifeDays) p.count = 0 // seen once long ago: that one no longer counts
        p.count++
        p.lastDay = today
        // a likely typo of a value learned already must be seen more often, so that a slip typed twice is not kept
        val needed = if (nearLearned(kind, PersonalValues.key(kind, value))) maxOf(config.nearThreshold, config.learnThreshold) else config.learnThreshold
        if (p.count < needed) {
            if (pending.size > config.maxPending) pending.entries.filter { it.key != k }.minByOrNull { it.value.lastDay }?.let { pending.remove(it.key) }
            return false
        }
        pending.remove(k)
        // the sightings a likely typo needed beyond the usual ones are not uses: it starts level with a value seen twice
        entries[k] = Entry(kind, value, p.count.toFloat(), today, p.count - (needed - config.learnThreshold))
        enforceCaps(today)
        return true
    }

    /** True if [value] of [kind] is learned (not only seen once). */
    @Synchronized
    fun contains(kind: PersonalKind, value: String): Boolean = entries.containsKey(id(kind, value))

    /**
     * The learned values of [kind] that start with [typed] (any case; a phone number by its digits), best first, at most
     * [limit]. A value equal to what is typed is left out: there is nothing to complete. An empty [typed] gives the best ones.
     * A likely typo of a value learned before it (see the class) is never placed above that value.
     */
    @Synchronized
    fun offers(kind: PersonalKind, typed: String, limit: Int): List<String> {
        if (limit <= 0 || entries.isEmpty()) return emptyList()
        val today = clock()
        val prefix = prefixKey(kind, typed)
        if (kind == PersonalKind.PHONE && typed.isNotBlank() && prefix.trimStart('+').isEmpty()) return emptyList()
        val ranked = entries.values.asSequence()
            .filter { it.kind == kind }
            .filter { e -> prefix.isEmpty() || keysFor(e).any { it.startsWith(prefix) && it != prefix } }
            .sortedWith(compareByDescending<Entry> { effective(it, today) }.thenByDescending { it.lastDay })
            .toMutableList()
        keepEstablishedFirst(ranked)
        return ranked.take(limit).map { it.value }
    }

    /**
     * Moves each value in [ranked] below every near value of [ranked] (see the class) that is more established: used more
     * often, or as often and learned first. The order is kept otherwise.
     */
    private fun keepEstablishedFirst(ranked: MutableList<Entry>) {
        if (ranked.size < 2) return
        val order = HashMap<Entry, Int>()
        for ((i, e) in entries.values.withIndex()) order[e] = i
        val keys = ranked.associateWith { PersonalValues.key(it.kind, it.value) }
        fun established(e: Entry, x: Entry) = e.uses > x.uses || (e.uses == x.uses && order.getValue(e) < order.getValue(x))
        var moved = true
        var rounds = 0
        while (moved && rounds++ < ranked.size * ranked.size) {
            moved = false
            loop@ for (i in ranked.indices) {
                val x = ranked[i]
                for (j in i + 1 until ranked.size) {
                    val e = ranked[j]
                    if (established(e, x) && nearCached(keys.getValue(x), keys.getValue(e))) {
                        ranked.removeAt(i)
                        ranked.add(j, x) // just below the established value
                        moved = true
                        break@loop
                    }
                }
            }
        }
    }

    /** True if a value of [kind] is learned whose key is one or two edits from [key] (not the same). */
    private fun nearLearned(kind: PersonalKind, key: String): Boolean =
        entries.values.any { it.kind == kind && near(key, PersonalValues.key(kind, it.value)) }

    /**
     * [near] of two learned values' keys, remembered: [offers] asks about the same learned values at every key typed. Memory
     * only, learned values only (never a value seen once), and emptied whenever a value is forgotten or read again.
     */
    private val nearKnown = HashMap<String, Boolean>()

    /** How many times [offers] had to work out [near] (for the tests of the cache). */
    internal var nearComputed = 0L
        private set

    private fun nearCached(a: String, b: String): Boolean {
        val k = if (a < b) "$a\u0000$b" else "$b\u0000$a"
        nearKnown[k]?.let { return it }
        if (nearKnown.size >= MAX_NEAR_CACHE) nearKnown.clear()
        nearComputed++
        return near(a, b).also { nearKnown[k] = it }
    }

    /** Every learned value, by kind, then best first. */
    @Synchronized
    fun all(): List<PersonalDetail> {
        val today = clock()
        return entries.values
            .sortedWith(compareBy<Entry> { it.kind.ordinal }.thenByDescending { effective(it, today) }.thenByDescending { it.lastDay })
            .map { PersonalDetail(it.kind, it.value, effective(it, today), it.lastDay, it.uses) }
    }

    @get:Synchronized
    val size: Int get() = entries.size

    /** Forgets [value] of [kind] (also if it was only seen once). True if it was learned. */
    @Synchronized
    fun forget(kind: PersonalKind, value: String): Boolean {
        val k = id(kind, value)
        pending.remove(k)
        nearKnown.clear()
        return entries.remove(k) != null
    }

    /**
     * Adds the learned values of [other] (the file, read late) to these (learned in memory meanwhile). A value in both keeps
     * the larger weight and use count and the later day. Values seen once stay as they are here.
     */
    @Synchronized
    fun absorb(other: PersonalDetails) {
        if (other === this) return
        nearKnown.clear()
        val theirs = synchronized(other) { other.entries.values.map { Entry(it.kind, it.value, it.weight, it.lastDay, it.uses) } }
        // the file's values were learned before the ones learned meanwhile: they come first (see [offers])
        val meanwhile = LinkedHashMap(entries)
        entries.clear()
        for (e in theirs) entries[id(e.kind, e.value)] = e
        for ((k, e) in meanwhile) {
            val mine = entries[k]
            if (mine == null) {
                entries[k] = e
            } else {
                mine.value = e.value // the spelling used last
                mine.weight = maxOf(mine.weight, e.weight)
                mine.uses = maxOf(mine.uses, e.uses)
                mine.lastDay = maxOf(mine.lastDay, e.lastDay)
            }
        }
        enforceCaps(clock())
    }


    /** Forgets everything, the values seen once included. */
    @Synchronized
    fun clear() {
        entries.clear()
        pending.clear()
        nearKnown.clear()
    }

    /** Forgets the values seen only once (memory only anyway): when learning is switched off. */
    @Synchronized
    fun dropPending() = pending.clear()

    /**
     * The learned values as UTF-8 text (sealed by the store): a header line, then one line per value:
     * `kind code TAB weight TAB last day TAB uses TAB value`, the value's line breaks written as `\n`.
     */
    @Synchronized
    fun serialize(): ByteArray {
        enforceCaps(clock())
        val sb = StringBuilder(HEADER).append('\n')
        for (e in entries.values) {
            sb.append(e.kind.code).append('\t').append(String.format(java.util.Locale.ROOT, "%.3f", e.weight)).append('\t')
                .append(e.lastDay).append('\t').append(e.uses).append('\t')
                .append(e.value.replace("\\", "\\\\").replace("\n", "\\n")).append('\n')
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Replaces the contents with [bytes] from [serialize]. Lines that do not parse, or whose value is not one [PersonalValues]
     * would keep, are skipped. A file with another header is rejected with [IllegalArgumentException], changing nothing.
     */
    @Synchronized
    fun load(bytes: ByteArray) {
        require(bytes.size <= MAX_FILE_BYTES) { "personal details file too large" }
        val lines = String(bytes, Charsets.UTF_8).lineSequence().iterator()
        require(lines.hasNext() && lines.next() == HEADER) { "not a Kaon personal details file" }
        entries.clear()
        nearKnown.clear()
        val today = clock()
        var n = 0
        while (lines.hasNext() && n < config.maxPerKind * PersonalKind.entries.size * 2) {
            val f = lines.next().split('\t', limit = 5)
            if (f.size != 5 || f[0].length != 1) continue
            val kind = PersonalKind.ofCode(f[0][0]) ?: continue
            val weight = f[1].toFloatOrNull()?.takeIf { it.isFinite() } ?: continue
            val day = f[2].toLongOrNull() ?: continue
            val uses = f[3].toIntOrNull() ?: continue
            val value = PersonalValues.clean(kind, unescape(f[4])) ?: continue
            entries[id(kind, value)] = Entry(kind, value, weight.coerceIn(0f, config.maxWeight), day.coerceIn(today - MAX_AGE_DAYS, today), uses.coerceAtLeast(0))
            n++
        }
        enforceCaps(today)
    }

    private fun unescape(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                sb.append(if (s[i + 1] == 'n') '\n' else s[i + 1])
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun id(kind: PersonalKind, value: String) = kind.code + PersonalValues.key(kind, value)

    /** The key of what is typed so far, compared with the start of a value's key. */
    private fun prefixKey(kind: PersonalKind, typed: String): String = when (kind) {
        PersonalKind.ADDRESS -> typed.lowercase(java.util.Locale.ROOT).replace('\n', ' ').replace(Regex("[ \\t\\u00a0]+"), " ").trimStart()
        else -> PersonalValues.key(kind, typed.trim())
    }

    /**
     * The keys what is typed may be the start of: the value's own, and for a phone number written with its country code
     * ("+91 98765 43210") also the number without it ("9876543210"), which is how many people start typing it.
     */
    private fun keysFor(e: Entry): List<String> {
        val k = PersonalValues.key(e.kind, e.value)
        if (e.kind != PersonalKind.PHONE || !e.value.startsWith("+")) return listOf(k)
        val sep = e.value.indexOfFirst { it == ' ' || it == '-' || it == '(' || it == '.' || it == '/' }
        if (sep < 0) return listOf(k)
        return listOf(k, e.value.substring(sep).filter { it in '0'..'9' })
    }

    private fun touch(e: Entry, today: Long) {
        e.weight = minOf(config.maxWeight, effective(e, today) + 1f)
        e.lastDay = today
        e.uses++
    }

    private fun effective(e: Entry, today: Long): Float {
        val age = (today - e.lastDay).coerceAtLeast(0)
        if (age == 0L) return e.weight
        return e.weight * Math.pow(0.5, age.toDouble() / config.halfLifeDays).toFloat()
    }

    private fun enforceCaps(today: Long) {
        if (entries.values.removeAll { effective(it, today) < config.minWeight }) nearKnown.clear()
        pending.values.removeAll { today - it.lastDay > config.halfLifeDays }
        for (kind in PersonalKind.entries) {
            val ofKind = entries.entries.filter { it.value.kind == kind }
            if (ofKind.size <= config.maxPerKind) continue
            ofKind.sortedBy { effective(it.value, today) }.take(ofKind.size - config.maxPerKind).forEach { entries.remove(it.key) }
            nearKnown.clear()
        }
    }

    companion object {
        /** A value this many character edits (or fewer, but not none) from a learned value of its kind is a likely typo of it. */
        const val NEAR_EDITS = 2

        /** True if keys [a] and [b] differ by one or two character edits (optimal string alignment: a swap is one). */
        internal fun near(a: String, b: String): Boolean {
            if (a == b || kotlin.math.abs(a.length - b.length) > NEAR_EDITS) return false
            val d = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) d[i][0] = i
            for (j in 0..b.length) d[0][j] = j
            for (i in 1..a.length) {
                var rowMin = Int.MAX_VALUE
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
                    d[i][j] = v
                    rowMin = minOf(rowMin, v)
                }
                if (rowMin > NEAR_EDITS) return false
            }
            return d[a.length][b.length] in 1..NEAR_EDITS
        }

        private const val MILLIS_PER_DAY = 86_400_000L
        private const val MAX_NEAR_CACHE = 2048
        private const val HEADER = "KAON-PERSONAL 1"
        private const val MAX_AGE_DAYS = 36_500L
        const val MAX_FILE_BYTES = 256_000
    }
}
