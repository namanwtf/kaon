package io.github.namanwtf.kaon.prediction

import java.util.Locale
import java.util.TreeMap

/** A word the user dictionary can offer, with a frequency on the same Zipf-like scale as the dictionaries (0..8). */
data class UserWord(val word: String, val form: String, val zipf: Float, val inDictionary: Boolean)

/**
 * What Kaon learns from the user, on the device only: new words (after [Config.learnThreshold] uses), words the user
 * picked from the suggestions, and word pairs for next-word prediction.
 *
 *  * `learningEnabled = false` (incognito, password and other sensitive fields) turns every `learn*` call into a
 *    no-op; reading still works.
 *  * Entries decay with a half-life ([Config.halfLifeDays]); the lists have hard size caps and drop the weakest
 *    entries first.
 *  * Only plain words are accepted (letters, apostrophes and hyphens, 2..[Config.maxWordLength] characters): numbers,
 *    e-mail addresses, URLs and anything with symbols are never stored, which also keeps most passwords out.
 *  * [serialize] / [deserialize] turn the whole thing into a small UTF-8 text file; the app does the file I/O.
 *  * Word pairs are stored only after they were seen [Config.learnThreshold] times and only when both words are known
 *    (in a main dictionary, as stated by the caller, or already learned), so a pair never hides a word that
 *    [learnedWords] does not list.
 *  * Anything seen fewer times than the threshold (a word typed once, a pair seen once) is kept in memory only and is
 *    never written by [serialize]: a word that was typed once, perhaps by mistake or a secret, does not reach the disk.
 *
 * Privacy limits, stated plainly: the plain-word filter cannot tell a password made of letters ("correcthorse") from a
 * word. Such a string is kept out only by `learningEnabled = false`, which the keyboard sets for password, incognito and
 * no-personalised-learning fields. [load], [importWordList] and [forget] ignore `learningEnabled` (they are explicit user
 * actions). Callers must not report words the user did not choose: not the word an auto-correction replaced, and not
 * a word that was backspaced away (when the user then picks a spelling on purpose, [learnPick] that one).
 *
 * All public methods are synchronized, so one instance can be shared between the IME thread and a background saver.
 *
 * @param clock returns the current day number (days since the epoch); injectable for tests.
 */
class UserDictionary(
    learningEnabled: Boolean = true,
    val config: Config = Config(),
    /**
     * Case rules for the keys. Must be the locale of the dictionary this one belongs to ([KdicDictionary.locale]; the engine
     * lower-cases with it), otherwise Turkish "I" and "\u0130" would be looked up under different keys.
     */
    val locale: Locale = Locale.ROOT,
    private val clock: () -> Long = { System.currentTimeMillis() / MILLIS_PER_DAY },
) {
    data class Config(
        /** A word that is not in any dictionary is learned after this many uses. */
        val learnThreshold: Int = 2,
        val maxWords: Int = 5000,
        val maxBigrams: Int = 20000,
        val maxPending: Int = 1000,
        /** Pairs seen fewer than [learnThreshold] times; memory only. */
        val maxPendingBigrams: Int = 2000,
        val maxWordLength: Int = 32,
        val halfLifeDays: Float = 120f,
        /** Entries whose decayed weight falls below this are dropped. */
        val minWeight: Float = 0.25f,
        /** Cap for any weight, so one obsessive word cannot dominate for years. */
        val maxWeight: Float = 64f,
        /** Undone auto-corrections that are remembered (see [rememberReverted]); the oldest are dropped first. */
        val maxReverted: Int = 300,
        /** An undone correction is forgotten after this many days without being undone again. */
        val revertedDays: Int = 365,
        /** The user's own corrections ([learnCorrection]) that are kept; the weakest (use and recency) go first. */
        val maxCorrections: Int = 300,
        /** Fixes seen once, memory only. */
        val maxPendingCorrections: Int = 300,
    )

    /** [chosen]: the user picked the word from the strip, swiped it, or undid its correction (see [isConfirmedWord]). */
    private class Entry(
        var weight: Float, var lastDay: Long, var inDictionary: Boolean, var form: String, var caps: Int, var uses: Int,
        var chosen: Boolean = false,
    )
    private class Pending(var count: Int, var lastDay: Long) {
        /** The last spelling seen away from the start of a sentence (see [learnTypedWord]'s atSentenceStart); memory only. */
        var form: String? = null
    }

    private val words = TreeMap<String, Entry>()
    private val pending = HashMap<String, Pending>()
    private val pendingBigrams = HashMap<String, Pending>()

    /** Undone auto-corrections: "typed TAB corrected" (both lower case) to the day it was last undone. Oldest first. */
    private val reverted = LinkedHashMap<String, Long>()
    private val bigrams = HashMap<String, HashMap<String, Entry>>()
    private var bigramCount = 0

    /** A word names followed: how often a name came after it, and how often any word did since the first name (both decaying). */
    private class NameContext(var names: Float, var total: Float, var lastDay: Long)

    /** By the word before ("hi", "with", "to"); see [learnNameAfter]. */
    private val nameContexts = HashMap<String, NameContext>()

    /** One of the user's own corrections ([learnCorrection]): its decaying weight, and how often its correction was undone since. */
    private class Fix(var weight: Float, var lastDay: Long, var rejects: Int)

    /** The user's corrections that are kept: typed (lower case) to what was meant (lower case) to its [Fix]. */
    private val fixes = HashMap<String, HashMap<String, Fix>>()

    /** Written under the lock, read without it: the keyboard thread never waits for a file being loaded to know there are none. */
    @Volatile
    private var fixCount = 0

    /** Fixes seen fewer than [Config.learnThreshold] times, "typed TAB meant"; memory only, never in [serialize]. */
    private val pendingFixes = HashMap<String, Pending>()

    /**
     * What the last sighting of a learned word changed ([learnTypedWord]): whether it made the word learned, added a use, added
     * a vote for a capital, and the spelling before it. [retractSighting] takes back exactly that, never a use the sighting did
     * not add (a capital at the start of a sentence adds none). The last few words only, memory only.
     */
    private class Sighting(val entry: Entry, val made: Boolean, val use: Boolean, val cap: Boolean, val formBefore: String)
    private val sightings = LinkedHashMap<String, Sighting>()

    /**
     * Changes whenever the set of learned words may have changed (a word learned, forgotten, cleared or read from a file), so a
     * list built from them (the swipe lexicon) knows to build itself again. Not on every use of a word. Only grows, and is never
     * the same for two changes in the process, even of two dictionaries.
     */
    @Volatile
    var wordsVersion = 0L
        private set

    /**
     * False in incognito, password and no-learning fields and while Never learn is on: every `learn*` call does nothing. Turned
     * off, the fixes by hand seen once and the last sightings ([Sighting]), memory only, are dropped too.
     */
    @Volatile
    var learningEnabled: Boolean = learningEnabled
        set(value) {
            field = value
            if (!value) synchronized(this) {
                changedOtherwise() // a swiped word's receipt from before is void
                pendingFixes.clear()
                sightings.clear()
            }
        }

    // -----------------------------------------------------------------------------------------------------------------
    // Learning

    /**
     * Call when the user finishes a word (space, punctuation, suggestion picked...). [knownInDictionary] says whether
     * any active dictionary has the word. Unknown words are counted and learned once seen [Config.learnThreshold]
     * times; known words are ignored here (use [learnPick] for the words the user explicitly chooses).
     *
     * [atSentenceStart]: the word began a sentence that the keyboard capitalises by itself, so a capital first letter there says
     * nothing about how the word is written ("Yaar, I am late" does not make "yaar" a name): such a sighting is not counted
     * towards the word's case either way, and a word seen only there is kept in lower case. False (the default) counts every
     * capital, as 0.1.8 did.
     */
    @Synchronized
    fun learnTypedWord(wordIn: String, knownInDictionary: Boolean, atSentenceStart: Boolean = false) {
        learned()
        val word = nfc(wordIn)
        if (!learningEnabled || knownInDictionary || !acceptable(word)) return
        val key = lower(word)
        val today = clock()
        val e = words[key]
        if (e != null) {
            val uses = e.uses
            val caps = e.caps
            val form = e.form
            touch(e, today, 1f)
            record(e, word, atSentenceStart)
            noteSighting(key, Sighting(e, made = false, use = e.uses > uses, cap = e.caps > caps, formBefore = form))
            return
        }
        sightings.remove(key)
        val p = pending.getOrPut(key) { Pending(0, today) }
        p.count++
        p.lastDay = today
        val uninformative = atSentenceStart && startCapital(word)
        if (!uninformative) p.form = word
        if (p.count >= config.learnThreshold) {
            pending.remove(key)
            // only a sentence start's capital this time: an earlier sighting elsewhere tells the case, else lower case until
            // the word is seen in the middle of a sentence (most words are lower case; a name soon is)
            val earlier = p.form
            val ne = Entry(p.count.toFloat(), today, false, if (uninformative) lower(word) else word, 0, 0)
            if (uninformative && earlier != null) record(ne, earlier) else record(ne, word, atSentenceStart)
            words[key] = ne
            noteSighting(key, Sighting(ne, made = true, use = false, cap = false, formBefore = ne.form))
            wordsVersion = VERSIONS.incrementAndGet()
            enforceCaps(today)
        } else if (pending.size > config.maxPending) {
            val oldest = pending.entries.minByOrNull { it.value.lastDay }
            if (oldest != null) pending.remove(oldest.key)
        }
    }

    /**
     * Call when the user taps a suggestion: boosts that word. Words not in any dictionary are learned at once.
     * [atSentenceStart] as for [learnTypedWord].
     */
    @Synchronized
    fun learnPick(wordIn: String, inDictionary: Boolean, atSentenceStart: Boolean = false) {
        changedOtherwise()
        val word = nfc(wordIn)
        if (!learningEnabled || !acceptable(word)) return
        val key = lower(word)
        val today = clock()
        val e = words[key]
        if (e != null) {
            touch(e, today, 1.5f)
            record(e, word, atSentenceStart)
            e.chosen = true
        } else {
            val ne = Entry(1.5f, today, inDictionary, if (atSentenceStart && startCapital(word)) lower(word) else word, 0, 0, chosen = true)
            record(ne, word, atSentenceStart)
            words[key] = ne
            pending.remove(key)
            if (!inDictionary) wordsVersion = VERSIONS.incrementAndGet()
            enforceCaps(today)
        }
    }

    /**
     * The user swiped [wordIn]: if it is a learned word, it is one they mean (see [isConfirmedWord]). Nothing else changes (the
     * swipe was already counted as a typed word).
     */
    @Synchronized
    fun confirm(wordIn: String) {
        learned()
        if (!learningEnabled) return
        words[lower(nfc(wordIn))]?.chosen = true
    }

    /**
     * True if [word] is a learned word (not a dictionary word) that the user clearly means: chosen from the strip, swiped, or
     * typed at least [CONFIRMED_USES] times, and not one slip away from a word of the dictionary ([oneSlipFrom]: one letter
     * replaced by a neighbouring key's, or two neighbouring letters swapped). A slip the user leaves in the text twice is
     * learned like any other word, but it is not taken for a word the user meant: "Learn how you type" does not learn its taps.
     */
    fun isConfirmedWord(word: String, keys: KeyNeighbours, inDictionary: (String) -> Boolean): Boolean {
        val key = lower(nfc(word))
        val confirmed = synchronized(this) {
            if (own.containsKey(key)) return true // the user added it by hand: a word they mean, slip or not
            val e = words[key] ?: return false
            !e.inDictionary && (e.chosen || e.uses >= CONFIRMED_USES)
        }
        return confirmed && !oneSlipFrom(key, keys, inDictionary)
    }

    /**
     * Call for each pair of consecutive words the user commits; [previous] is empty for the start of a sentence.
     * [previousKnown] / [nextKnown] say whether the word is in a main dictionary. A pair is stored only if both words
     * are known (in a dictionary or already learned) and it has been seen [Config.learnThreshold] times, so one
     * stray entry never becomes a suggestion. One-letter words ("I", "a") are allowed here.
     */
    @Synchronized
    fun learnBigram(previousIn: String, nextIn: String, previousKnown: Boolean = false, nextKnown: Boolean = false) {
        learned()
        if (!learningEnabled) return
        val previous = nfc(previousIn)
        val next = nfc(nextIn)
        if (previous.isNotEmpty() && !acceptableInPair(previous)) return
        if (!acceptableInPair(next)) return
        val a = lower(previous)
        val b = lower(next)
        if (a.isNotEmpty() && !previousKnown && !words.containsKey(a)) return
        if (!nextKnown && !words.containsKey(b)) return
        val today = clock()
        val m = bigrams.getOrPut(a) { HashMap() }
        val e = m[b]
        if (e != null) {
            touch(e, today, 1f)
            return
        }
        if (m.isEmpty()) bigrams.remove(a)
        val key = a + '\u0000' + b
        val p = pendingBigrams.getOrPut(key) { Pending(0, today) }
        p.count++
        p.lastDay = today
        if (p.count >= config.learnThreshold) {
            pendingBigrams.remove(key)
            bigrams.getOrPut(a) { HashMap() }[b] = Entry(p.count.toFloat(), today, false, b, 0, 0)
            bigramCount++
            enforceCaps(today)
        } else if (pendingBigrams.size > config.maxPendingBigrams) {
            pendingBigrams.entries.minByOrNull { it.value.lastDay }?.let { pendingBigrams.remove(it.key) }
        }
    }

    /**
     * What learning one committed word may change, recorded before it is learned, so that [takeBack] can put it back exactly
     * (a swiped word the user then replaced from the bar was not meant). Opaque; memory only; valid only for the dictionary that
     * issued it and only while nothing but the word's own learning changed that dictionary ([seal]).
     */
    class Receipt internal constructor(
        internal val owner: UserDictionary,
        internal val otherChangesAt: Long,
        internal val restore: () -> Boolean,
    ) {
        /** [UserDictionary.changes] right after the word was learned ([seal]); -1 until then, or when it cannot be taken back. */
        internal var sealedAt = -1L
    }

    /**
     * Every change of what is held here: learning included. A [Receipt] is taken back only while this has not moved since
     * the word it was issued for was learned.
     */
    private var changes = 0L

    /**
     * Changes other than learning a word, its pair and its name context: a file read or merged in, clearing, forgetting, a
     * sighting retracted, the corrections, an import, learning switched off. A [Receipt] issued before one of them is void.
     */
    private var otherChanges = 0L

    private fun learned() {
        changes++
    }

    private fun changedOtherwise() {
        changes++
        otherChanges++
    }

    /**
     * Records the state that [learnTypedWord] / [confirm] of [wordIn] and [learnBigram] / [learnNameAfter] of [previousIn] then
     * [wordIn] may change: the word (its weight, uses, case votes, whether it was chosen, or that it was only pending or not
     * there), its last sighting, the pair (kept or pending) and the name context of [previousIn]. Call it right before learning
     * the word, and [seal] right after; [previousIn] null when no pair is learned (a cut word), "" for the start of a sentence.
     * [takeBack] restores exactly that, so a pair seen once before stays pending, a weight at [Config.maxWeight] loses only what
     * was really added, and a word confirmed by the swipe goes back to unconfirmed.
     *
     * Not undone: words or pairs the size limits dropped while it was learned (the weakest, see [Config.maxWords]).
     */
    @Synchronized
    fun receipt(wordIn: String, previousIn: String?): Receipt {
        val key = lower(nfc(wordIn))
        val word = words[key]?.let { copyOf(it) }
        val wordEntry = words[key]
        val pend = pending[key]?.let { copyOf(it) }
        val sighting = sightings[key]
        val a = previousIn?.let { lower(nfc(it)) }
        val pairKey = a?.let { it + '\u0000' + key }
        val pair = a?.let { bigrams[it]?.get(key) }?.let { copyOf(it) }
        val pendPair = pairKey?.let { pendingBigrams[it] }?.let { copyOf(it) }
        val names = a?.let { nameContexts[it] }?.let { NameContext(it.names, it.total, it.lastDay) }
        return Receipt(this, otherChanges) {
            var changed = false
            // the word
            val now = words[key]
            if (word == null) {
                if (now != null) {
                    words.remove(key)
                    wordsVersion = VERSIONS.incrementAndGet()
                    changed = true
                }
            } else if (now != null && now === wordEntry) {
                if (!same(now, word)) {
                    setFrom(now, word)
                    changed = true
                }
            } else {
                words[key] = word
                wordsVersion = VERSIONS.incrementAndGet()
                changed = true
            }
            if (!samePending(pending[key], pend)) {
                if (pend == null) pending.remove(key) else pending[key] = pend
                changed = true
            }
            if (sighting == null) sightings.remove(key) else sightings[key] = sighting
            if (a != null && pairKey != null) {
                // the pair
                val m = bigrams[a]
                if (pair == null) {
                    if (m?.remove(key) != null) {
                        if (m.isEmpty()) bigrams.remove(a)
                        recount()
                        changed = true
                    }
                } else {
                    val cur = m?.get(key)
                    if (cur == null) {
                        bigrams.getOrPut(a) { HashMap() }[key] = pair
                        recount()
                        changed = true
                    } else if (!same(cur, pair)) {
                        setFrom(cur, pair)
                        changed = true
                    }
                }
                if (!samePending(pendingBigrams[pairKey], pendPair)) {
                    if (pendPair == null) pendingBigrams.remove(pairKey) else pendingBigrams[pairKey] = pendPair
                    changed = true
                }
                val nc = nameContexts[a]
                if (names == null) {
                    if (nameContexts.remove(a) != null) changed = true
                } else if (nc == null || nc.names != names.names || nc.total != names.total || nc.lastDay != names.lastDay) {
                    nameContexts[a] = names
                    changed = true
                }
            }
            changed
        }
    }

    /**
     * The word [receipt] was issued for is learned now: from here on, any change makes the receipt void. If something other
     * than learning changed this dictionary since the receipt was issued (a file merged in meanwhile), it is void already.
     */
    @Synchronized
    fun seal(receipt: Receipt) {
        receipt.sealedAt = if (receipt.owner === this && receipt.otherChangesAt == otherChanges) changes else -1L
    }

    /**
     * Puts back what [receipt] recorded. Refused (false) when the receipt is not this dictionary's, was not sealed, or anything
     * changed here since it was sealed (a file merged in, a word forgotten or cleared, more learning), and while learning is
     * off: what it recorded may no longer be what was there. Returns whether anything changed.
     */
    @Synchronized
    fun takeBack(receipt: Receipt): Boolean {
        if (!learningEnabled || receipt.owner !== this || receipt.sealedAt < 0 || receipt.sealedAt != changes) return false
        receipt.sealedAt = -1L // once
        val changed = receipt.restore()
        if (changed) changedOtherwise()
        return changed
    }

    private fun same(e: Entry, o: Entry) = e.weight == o.weight && e.lastDay == o.lastDay && e.inDictionary == o.inDictionary &&
        e.form == o.form && e.caps == o.caps && e.uses == o.uses && e.chosen == o.chosen

    private fun samePending(p: Pending?, o: Pending?) =
        if (p == null || o == null) p == null && o == null else p.count == o.count && p.lastDay == o.lastDay && p.form == o.form

    private fun copyOf(e: Entry) = Entry(e.weight, e.lastDay, e.inDictionary, e.form, e.caps, e.uses, e.chosen)
    private fun copyOf(p: Pending) = Pending(p.count, p.lastDay).also { it.form = p.form }
    private fun setFrom(e: Entry, from: Entry) {
        e.weight = from.weight
        e.lastDay = from.lastDay
        e.inDictionary = from.inDictionary
        e.form = from.form
        e.caps = from.caps
        e.uses = from.uses
        e.chosen = from.chosen
    }

    /**
     * Call after [learnTypedWord] / [learnPick] for every word ([wordIn], as typed) that followed [previousIn] in the same
     * sentence. When the word is one of the user's names (a learned word written with a capital first letter), [previousIn] is
     * counted as a word names follow ("hi", "with", "to"...); from then on every word after it is counted too, so the share of
     * names after it is known ([namesAfter]). Learned from the user's own typing, in any language; only the previous word and
     * two decaying counts are kept (the names are the learned words themselves).
     */
    @Synchronized
    fun learnNameAfter(previousIn: String, wordIn: String) {
        learned()
        if (!learningEnabled) return
        val previous = nfc(previousIn)
        if (previous.isEmpty() || !acceptableInPair(previous)) return
        val key = lower(previous)
        val word = nfc(wordIn)
        val e = words[lower(word)]
        val name = e != null && startCapital(word) && isName(e)
        val c = nameContexts[key]
        if (c == null && !name) return
        val today = clock()
        if (c == null) {
            nameContexts[key] = NameContext(1f, 1f, today)
            if (nameContexts.size > MAX_NAME_CONTEXTS) {
                nameContexts.entries.minByOrNull { effectiveNames(it.value, today) }?.let { nameContexts.remove(it.key) }
            }
            return
        }
        val f = decay(c.lastDay, today)
        c.names = minOf(config.maxWeight, c.names * f + if (name) 1f else 0f)
        c.total = minOf(config.maxWeight * NAME_TOTAL_ROOM, c.total * f + 1f)
        c.lastDay = today
    }

    /**
     * The user's names to offer after [previous] (see [learnNameAfter]), at most [limit], strongest first, each with its
     * probability of coming next: the share of names after [previous] (names / (all words after it + [NAME_PRIOR]), so a few
     * sightings count for little) times the name's share of all the user's names. Nothing until names followed [previous] at
     * least [Config.learnThreshold] times and make at least [MIN_NAME_SHARE] of what follows it. The probability is on the
     * scale of the dictionaries' word pairs, so a name only beats a common follower when it is as likely.
     */
    @Synchronized
    fun namesAfter(previous: String, limit: Int): List<Pair<String, Float>> {
        if (limit <= 0 || nameContexts.isEmpty()) return emptyList()
        val c = nameContexts[lower(previous)] ?: return emptyList()
        val today = clock()
        val count = effectiveNames(c, today)
        if (count < config.learnThreshold) return emptyList()
        val share = count / (c.total * decay(c.lastDay, today) + NAME_PRIOR)
        if (share < MIN_NAME_SHARE) return emptyList()
        var total = 0f
        val names = ArrayList<Pair<String, Float>>()
        for (e in words.values) {
            if (!isName(e)) continue
            val w = effective(e, today)
            total += w
            names += e.form to w
        }
        if (total <= 0f) return emptyList()
        names.sortByDescending { it.second }
        return names.take(limit).map { it.first to share * it.second / total }
    }

    private fun decay(lastDay: Long, today: Long): Float {
        val age = (today - lastDay).coerceAtLeast(0)
        return if (age == 0L) 1f else Math.pow(0.5, age.toDouble() / config.halfLifeDays).toFloat()
    }

    private fun effectiveNames(c: NameContext, today: Long): Float = c.names * decay(c.lastDay, today)

    /** A learned word the user writes with a capital first letter and in lower case after it ("Naman", "Pune"; not "NASA"). */
    private fun isName(e: Entry): Boolean = !e.inDictionary && e.form.isNotEmpty() && startCapital(e.form)

    /** "Naman": a capital first letter, and lower case after it. */
    private fun startCapital(w: String): Boolean =
        w.isNotEmpty() && w[0].isUpperCase() && w.drop(1).none { it.isUpperCase() } && w.any { it.isLowerCase() }

    /** Removes one word (and every pair containing it). Returns whether there was anything to remove. */
    @Synchronized
    fun forget(word: String): Boolean {
        changedOtherwise()
        val key = lower(word)
        var removed = words.remove(key) != null
        sightings.remove(key)
        if (removed) wordsVersion = VERSIONS.incrementAndGet()
        if (pending.remove(key) != null) removed = true
        if (reverted.keys.removeAll { it.substringBefore('\t') == key || it.substringAfter('\t') == key }) removed = true
        if (nameContexts.remove(key) != null) removed = true
        // the user's corrections from or into the word go with it
        if (pendingFixes.keys.removeAll { it.substringBefore('\t') == key || it.substringAfter('\t') == key }) removed = true
        if (fixes.remove(key) != null) removed = true
        for (m in fixes.values) if (m.remove(key) != null) removed = true
        fixes.values.removeAll { it.isEmpty() }
        fixCount = fixes.values.sumOf { it.size }
        if (bigrams.remove(key) != null) {
            removed = true
            recount()
        }
        var changed = false
        for (m in bigrams.values) if (m.remove(key) != null) changed = true
        if (changed) {
            removed = true
            recount()
        }
        bigrams.values.removeAll { it.isEmpty() }
        return removed
    }

    /**
     * The user undid the automatic correction of [typed] into [corrected] and then finished the word as typed. Remembers the
     * pair, so [isReverted] is true and the engine does not make that same correction again (case is ignored: undoing
     * "teh" -> "the" also covers "Teh"). Kept on the device with the learned words, capped at [Config.maxReverted], cleared
     * with them, and only while [learningEnabled] (never in incognito or password fields). Only plain words are kept.
     */
    @Synchronized
    fun rememberReverted(typed: String, corrected: String) {
        changedOtherwise()
        if (!learningEnabled) return
        val key = revertedKey(typed, corrected) ?: return
        reverted.remove(key)
        reverted[key] = clock()
        enforceRevertedCap()
    }

    /** The undone corrections that are remembered, as (typed, corrected) pairs in lower case, sorted. */
    @Synchronized
    fun revertedPairs(): List<Pair<String, String>> =
        reverted.keys.map { it.substringBefore('\t') to it.substringAfter('\t') }.sortedWith(compareBy({ it.first }, { it.second }))

    /** Forgets the undone correction of [typed] into [corrected]; true if it was remembered. */
    @Synchronized
    fun forgetRevertedPair(typed: String, corrected: String): Boolean {
        changedOtherwise()
        val key = revertedKey(typed, corrected) ?: return false
        return reverted.remove(key) != null
    }

    /**
     * Forgets every undone correction whose typed word is [typed] (whatever it was corrected into) and nothing else: unlike
     * [forget] it leaves the word's own weight alone, so it is safe for a word of the main dictionary. True if there was one.
     */
    @Synchronized
    fun forgetRevertedFor(typed: String): Boolean {
        changedOtherwise()
        val key = revertedWord(typed) ?: return false
        return reverted.keys.removeAll { it.substringBefore('\t') == key }
    }

    /** True if the user undid exactly this correction before (see [rememberReverted]). */
    @Synchronized
    fun isReverted(typed: String, corrected: String): Boolean {
        if (reverted.isEmpty()) return false
        val key = revertedKey(typed, corrected) ?: return false
        return reverted.containsKey(key)
    }

    /** Number of undone corrections that are remembered. */
    @get:Synchronized
    val revertedCount: Int get() = reverted.size

    // -----------------------------------------------------------------------------------------------------------------
    // The user's own corrections ("Learn from your corrections")

    /**
     * The user fixed [typedIn] by hand into [meantIn] (backspaced into it and typed it again, deleted it and typed another word
     * in its place, or picked [meantIn] from the bar instead). Counted; once the same pair has been seen
     * [Config.learnThreshold] times it is kept ([correctionFor] then gives it, and the keyboard corrects [typedIn] by itself).
     * A pair seen once is held in memory only. Only words of letters and apostrophes (2 to [Config.maxWordLength] characters),
     * never two spellings of the same word, and only while [learningEnabled]. The caller decides which fixes count (names,
     * personal details and secrets never do). A pair fixed again after it was undone is the user's again: the undone
     * correction is forgotten. Returns true when a kept pair was added or used.
     */
    @Synchronized
    fun learnCorrection(typedIn: String, meantIn: String, noted: Boolean = false): Boolean {
        changedOtherwise()
        if (!learningEnabled) return false
        val typed = fixWord(typedIn) ?: return false
        val meant = fixWord(meantIn) ?: return false
        if (typed == meant) return false
        val today = clock()
        reverted.remove("$typed\t$meant")
        val kept = fixes[typed]?.get(meant)
        if (kept != null) {
            kept.weight = minOf(config.maxWeight, effectiveFix(kept, today) + 1f)
            kept.lastDay = today
            kept.rejects = 0
            return true
        }
        val key = "$typed\t$meant"
        val p = if (noted) pendingFixes[key] ?: return false else countFix(key, today)
        if (p.count < config.learnThreshold) return false
        pendingFixes.remove(key)
        // kept: the other way round is no longer what the user means, so a pair and its reverse never both stand (no loop).
        // A fix back seen fewer times than that changes nothing.
        removeFix(meant, typed)
        pendingFixes.remove("$meant\t$typed")
        fixes.getOrPut(typed) { HashMap() }[meant] = Fix(p.count.toFloat(), today, 0)
        fixCount++
        enforceFixCap(today)
        return true
    }

    /**
     * Counts one fix by hand of [typedIn] into [meantIn] (memory only) without keeping it, and returns how many times it has
     * been seen ([Config.learnThreshold] or more for a kept pair). [learnCorrection] with `noted = true` then keeps it when it is
     * worth it; a fix that is not (into a name, say) is still counted, so the caller can tell a slip fixed again and again.
     */
    @Synchronized
    fun noteFix(typedIn: String, meantIn: String): Int {
        changedOtherwise()
        if (!learningEnabled) return 0
        val typed = fixWord(typedIn) ?: return 0
        val meant = fixWord(meantIn) ?: return 0
        if (typed == meant) return 0
        if (fixes[typed]?.containsKey(meant) == true) return maxOf(config.learnThreshold, 2)
        return countFix("$typed\t$meant", clock()).count
    }

    private fun countFix(key: String, today: Long): Pending {
        val p = pendingFixes.getOrPut(key) { Pending(0, today) }
        if (today - p.lastDay > config.halfLifeDays) p.count = 0
        p.count++
        p.lastDay = today
        if (pendingFixes.size > config.maxPendingCorrections) {
            pendingFixes.entries.filter { it.key != key }.minByOrNull { it.value.lastDay }?.let { pendingFixes.remove(it.key) }
        }
        return p
    }

    /**
     * The keyboard made the user's own correction of [typed] into [meant] and the user kept it (it was committed): the pair is
     * in use, so it is renewed like a word typed again and does not decay away while it does its job. The undo count stays.
     */
    @Synchronized
    fun usedCorrection(typed: String, meant: String): Boolean {
        changedOtherwise()
        if (!learningEnabled) return false
        val a = fixWord(typed) ?: return false
        val b = fixWord(meant) ?: return false
        val f = fixes[a]?.get(b) ?: return false
        val today = clock()
        f.weight = minOf(config.maxWeight, effectiveFix(f, today) + 1f)
        f.lastDay = today
        return true
    }

    /**
     * Keeps only the pairs [keep] accepts (typed, meant, both lower case): for pairs read from a file the user imported, which
     * the keyboard checks as it checks the pairs it learns. Returns true if one was dropped.
     */
    @Synchronized
    fun retainCorrections(keep: (String, String) -> Boolean): Boolean {
        changedOtherwise()
        var dropped = false
        for (a in fixes.keys.toList()) for (b in fixes[a]?.keys?.toList().orEmpty()) {
            if (!keep(a, b) && removeFix(a, b)) dropped = true
        }
        return dropped
    }

    /** What the user taught the keyboard [typed] means ([learnCorrection]), lower case; null if nothing (or only an undone one). */
    @Synchronized
    fun correctionFor(typed: String): String? {
        if (fixCount == 0) return null
        val key = fixWord(typed) ?: return null
        val m = fixes[key] ?: return null
        val today = clock()
        var best: String? = null
        var bestWeight = 0f
        for ((meant, f) in m) {
            val w = effectiveFix(f, today)
            if (w < config.minWeight || reverted.containsKey("$key\t$meant")) continue
            if (best == null || w > bestWeight) {
                best = meant
                bestWeight = w
            }
        }
        return best
    }

    /**
     * The user undid the correction of [typed] into [meant] that a kept pair made. The second undo (with no fix of the pair in
     * between) forgets the pair, and the correction is remembered as undone ([isReverted]), so the keyboard does not make it
     * again by any rule. Returns true when the pair was forgotten; false when it is kept for now or was not one of the user's.
     */
    @Synchronized
    fun rejectCorrection(typed: String, meant: String): Boolean {
        changedOtherwise()
        val a = fixWord(typed) ?: return false
        val b = fixWord(meant) ?: return false
        val f = fixes[a]?.get(b) ?: return false
        f.rejects++
        if (f.rejects < MAX_REJECTS) return false
        removeFix(a, b)
        if (learningEnabled) {
            reverted.remove("$a\t$b")
            reverted["$a\t$b"] = clock()
            enforceRevertedCap()
        }
        return true
    }

    /** True if the user's own pair turns [typed] into [meant]. */
    @Synchronized
    fun hasCorrection(typed: String, meant: String): Boolean {
        val a = fixWord(typed) ?: return false
        val b = fixWord(meant) ?: return false
        return fixes[a]?.containsKey(b) == true
    }

    /** The kept pairs, (typed, meant) in lower case, sorted: what Settings lists as "Your corrections". */
    @Synchronized
    fun correctionPairs(): List<Pair<String, String>> =
        fixes.flatMap { (a, m) -> m.keys.map { a to it } }.sortedWith(compareBy({ it.first }, { it.second }))

    /** Number of kept pairs. Never waits (the keyboard thread asks it on every keystroke). */
    val correctionCount: Int get() = fixCount

    /**
     * Forgets every fix by hand seen fewer than [Config.learnThreshold] times (memory only), as "Remove all corrections" does
     * with the kept ones; true if there was one.
     */
    @Synchronized
    fun forgetFixesSeenOnce(): Boolean {
        changedOtherwise()
        val any = pendingFixes.isNotEmpty()
        pendingFixes.clear()
        return any
    }

    /** Forgets the pair [typed] to [meant], kept or seen once; true if it was kept. */
    @Synchronized
    fun forgetCorrection(typed: String, meant: String): Boolean {
        changedOtherwise()
        val a = fixWord(typed) ?: return false
        val b = fixWord(meant) ?: return false
        pendingFixes.remove("$a\t$b")
        return removeFix(a, b)
    }

    /** Forgets every pair that corrects into [meant] (holding the corrected word on the bar); true if one was kept. */
    @Synchronized
    fun forgetCorrectionsTo(meant: String): Boolean {
        changedOtherwise()
        val b = fixWord(meant) ?: return false
        pendingFixes.keys.removeAll { it.substringAfter('\t') == b }
        var any = false
        for (a in fixes.keys.toList()) if (removeFix(a, b)) any = true
        return any
    }

    /**
     * The word [typedIn], just committed and counted as typed ([learnTypedWord]), was then fixed by hand into another word: that
     * sighting does not count as a use, so a slip or short form the user always fixes is never learned as a word of theirs.
     * A word seen fewer than [Config.learnThreshold] times goes back by one. A learned word goes back to being seen once only
     * if this very sighting is what made it learned (never picked) and it is not a name ([name]): a learned name, or a word the
     * user also typed on purpose, is never forgotten here. Otherwise exactly what the sighting added is taken back (see
     * [Sighting]): its use if it counted one (a capital at the start of a sentence counts none), its vote for a capital, and a
     * weight of one. A sighting no longer remembered takes back the weight only. Returns true when something changed.
     */
    @Synchronized
    fun retractSighting(typedIn: String, name: Boolean): Boolean {
        changedOtherwise()
        if (!learningEnabled) return false
        val key = lower(nfc(typedIn))
        val p = pending[key]
        if (p != null) {
            if (--p.count <= 0) pending.remove(key)
            return true
        }
        val e = words[key] ?: return false
        val s = sightings.remove(key)?.takeIf { it.entry === e }
        if (e.inDictionary || e.chosen) return false
        val today = clock()
        if (s != null && s.made && !name && !isName(e)) {
            words.remove(key)
            wordsVersion = VERSIONS.incrementAndGet()
            dropPairsOf(key)
            if (config.learnThreshold > 1) pending[key] = Pending(config.learnThreshold - 1, today)
            return true
        }
        if (s != null && !s.made) {
            if (s.use) e.uses = (e.uses - 1).coerceAtLeast(0)
            if (s.cap) e.caps = (e.caps - 1).coerceAtLeast(0)
            e.form = s.formBefore
        }
        e.weight = (effective(e, today) - 1f).coerceAtLeast(config.minWeight)
        e.lastDay = today
        return true
    }

    /**
     * [typedIn] was a slip the user fixed by hand: if it was learned as a word only from such typing (not in a dictionary, never
     * picked or swiped, typed fewer than [CONFIRMED_USES] times), it is forgotten as a word (and its word pairs); a sighting not
     * learned yet is dropped too. A word the user also uses on purpose stays, and so does a learned name (checked here, on this
     * dictionary's own data: a file merged in later is checked against what it holds). The user's corrections of it stay.
     * Returns true when something was forgotten. Only while [learningEnabled].
     */
    @Synchronized
    fun unlearnSlip(typedIn: String): Boolean {
        changedOtherwise()
        if (!learningEnabled) return false
        val key = lower(nfc(typedIn))
        var removed = pending.remove(key) != null
        val e = words[key]
        if (e != null && !e.inDictionary && !e.chosen && e.uses < CONFIRMED_USES && !isName(e)) {
            words.remove(key)
            sightings.remove(key)
            wordsVersion = VERSIONS.incrementAndGet()
            dropPairsOf(key)
            removed = true
        }
        return removed
    }

    /** Forgets the word pairs and the name context of [key], a word no longer learned. */
    private fun dropPairsOf(key: String) {
        nameContexts.remove(key)
        if (bigrams.remove(key) != null) recount()
        var changed = false
        for (m in bigrams.values) if (m.remove(key) != null) changed = true
        bigrams.values.removeAll { it.isEmpty() }
        if (changed) recount()
        pendingBigrams.keys.removeAll { it.substringBefore('\u0000') == key || it.substringAfter('\u0000') == key }
    }

    private fun removeFix(a: String, b: String): Boolean {
        val m = fixes[a] ?: return false
        if (m.remove(b) == null) return false
        if (m.isEmpty()) fixes.remove(a)
        fixCount--
        return true
    }

    private fun effectiveFix(f: Fix, today: Long): Float = f.weight * decay(f.lastDay, today)

    private fun enforceFixCap(today: Long) {
        if (fixCount == 0) return
        for (m in fixes.values) m.entries.removeAll { effectiveFix(it.value, today) < config.minWeight }
        fixes.values.removeAll { it.isEmpty() }
        fixCount = fixes.values.sumOf { it.size }
        pendingFixes.values.removeAll { today - it.lastDay > config.halfLifeDays }
        if (fixCount > config.maxCorrections) {
            val all = fixes.flatMap { (a, m) -> m.map { Triple(a, it.key, it.value) } }
            all.sortedWith(compareBy<Triple<String, String, Fix>> { effectiveFix(it.third, today) }.thenBy { it.third.lastDay })
                .take(fixCount - config.maxCorrections).forEach { removeFix(it.first, it.second) }
        }
    }

    /** A word a correction pair may hold: letters and apostrophes only (straight), lower case, composed; null if not. */
    private fun fixWord(word: String): String? {
        val w = lower(nfc(word.replace('’', '\'')))
        if (w.length < 2 || w.length > config.maxWordLength) return null
        var letters = 0
        for (c in w) {
            when {
                Character.isLetter(c) -> letters++
                c == '\'' || Character.getType(c) == Character.NON_SPACING_MARK.toInt() ||
                    Character.getType(c) == Character.COMBINING_SPACING_MARK.toInt() -> Unit
                else -> return null
            }
        }
        if (!Character.isLetter(w[0]) || w.last() == '\'') return null
        return if (letters >= 1) w else null
    }

    /** Forgets everything. */
    @Synchronized
    fun clear() {
        changedOtherwise()
        reverted.clear()
        words.clear()
        pending.clear()
        bigrams.clear()
        pendingBigrams.clear()
        nameContexts.clear()
        fixes.clear()
        pendingFixes.clear()
        sightings.clear()
        fixCount = 0
        bigramCount = 0
        wordsVersion = VERSIONS.incrementAndGet()
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Queries (also available when learning is disabled)

    @get:Synchronized
    val wordCount: Int get() = words.size

    @get:Synchronized
    val bigramTotal: Int get() = bigramCount

    /** True if [word] (any case) is a learned word that is not in the main dictionaries, or one of the user's own ([setOwnWords]). */
    @Synchronized
    fun isLearnedWord(word: String): Boolean = lower(word).let { k -> words[k]?.inDictionary == false || own.containsKey(k) }

    /** True if [word] (any case) is a learned word the user writes as a name, with a capital ("Priya", "Pune"). */
    @Synchronized
    fun isLearnedName(word: String): Boolean = words[lower(nfc(word))]?.let { isName(it) } == true

    /** How [word] (lower case) is written as a learned word or one of the user's own ("Kaon", "iPhone"), or null if it is neither. */
    @Synchronized
    fun learnedForm(word: String): String? = lower(nfc(word)).let { k -> own[k] ?: words[k]?.takeIf { !it.inDictionary }?.form }

    /** Extra Zipf-scale score for a main-dictionary word the user has picked before (0 if none). */
    @Synchronized
    fun boostFor(word: String): Float {
        val e = words[lower(word)] ?: return 0f
        if (!e.inDictionary) return 0f
        return minOf(MAX_BOOST, BOOST_PER_LOG2 * log2(1f + effective(e, clock())))
    }

    /** Learned words (not in the main dictionaries) and picked dictionary words starting with [prefix] (lower-case). */
    @Synchronized
    fun completions(prefix: String, limit: Int = 12): List<UserWord> {
        if (prefix.isEmpty() || (words.isEmpty() && own.isEmpty())) return emptyList()
        val today = clock()
        val found = words.subMap(prefix, prefix + '￿').entries.map { toUserWord(it.key, it.value, today) }
        return withOwn(found, own.subMap(prefix, prefix + '￿'))
            .sortedByDescending { it.zipf }
            .take(limit)
    }

    /**
     * Learned words that could be corrections of [typed]: same length +-2 and not obviously different. With [taps] (where each
     * letter of [typed] was tapped, from [tapOffset] on) a substituted letter costs what its tap says, as for dictionary words.
     */
    @Synchronized
    fun nearWords(
        typed: String, bound: Float, costs: EditCosts, neighbours: KeyNeighbours,
        taps: TouchEvidence? = null, tapOffset: Int = 0, spatial: SpatialCosts = SpatialCosts.OFF,
    ): List<Pair<UserWord, Float>> {
        if (words.isEmpty() && own.isEmpty()) return emptyList()
        val today = clock()
        val out = ArrayList<Pair<UserWord, Float>>()
        for ((k, e) in words) {
            if (e.inDictionary || kotlin.math.abs(k.length - typed.length) > 2) continue
            val d = weightedDistance(typed, k, costs, neighbours, bound, taps, tapOffset, spatial)
            if (d <= bound) out.add(withOwnZipf(toUserWord(k, e, today)) to d)
        }
        for ((k, form) in own) {
            if (words[k]?.inDictionary == false || kotlin.math.abs(k.length - typed.length) > 2) continue // listed above
            val d = weightedDistance(typed, k, costs, neighbours, bound, taps, tapOffset, spatial)
            if (d <= bound) out.add(UserWord(k, form, OWN_ZIPF, false) to d)
        }
        return out
    }

    /** Words the user typed after [previous] ("" for sentence start), strongest first, with a weight (>= minWeight). */
    @Synchronized
    fun followersOf(previous: String, limit: Int = 8): List<Pair<String, Float>> {
        val m = bigrams[lower(previous)] ?: return emptyList()
        val today = clock()
        return m.entries.map { it.key to effective(it.value, today) }
            .filter { it.second >= config.minWeight }
            .sortedByDescending { it.second }
            .take(limit)
    }

    /**
     * Every word the user typed after [previous] with its weight (>= minWeight), in no order: one pass, nothing sorted (the
     * swipe's sentence context needs each word's share of all of them, not a ranking).
     */
    @Synchronized
    fun followerWeights(previous: String): List<Pair<String, Float>> {
        val m = bigrams[lower(previous)] ?: return emptyList()
        val today = clock()
        val out = ArrayList<Pair<String, Float>>(m.size)
        for ((w, e) in m) {
            val v = effective(e, today)
            if (v >= config.minWeight) out += w to v
        }
        return out
    }

    /** The learned words (not in the main dictionaries) with their spelling and frequency, strongest first (for swipe typing). */
    @Synchronized
    fun learnedWordFrequencies(): List<UserWord> {
        val today = clock()
        return withOwn(words.entries.filter { !it.value.inDictionary }.map { toUserWord(it.key, it.value, today) }, own)
            .sortedByDescending { it.zipf }
    }

    /** Learned word list (the words themselves, in the spelling the user uses: "Kaon", "iPhone"), sorted, for showing or exporting. */
    @Synchronized
    fun learnedWords(): List<String> =
        words.entries.filter { !it.value.inDictionary }.map { it.value.form }.sortedWith(String.CASE_INSENSITIVE_ORDER.thenBy { it })

    // -----------------------------------------------------------------------------------------------------------------
    // The user's own words

    /**
     * Words the user added by hand (Settings, "Your words and shortcuts"), key (lower case) to the spelling they gave. They are
     * kept by the app in a file of their own, not here: [setOwnWords] gives them, they are never written by [serialize], never
     * listed by [learnedWords], never removed by [forget] or [clear], and they never decay. Here they count as learned words
     * that are always known ([isLearnedWord], so they are never corrected away), offered as completions and corrections at
     * [OWN_ZIPF], and swiped ([learnedWordFrequencies]). Replaced whole, read under the lock.
     */
    private var own = TreeMap<String, String>()

    /** Puts the user's own words (as they wrote them) in place of the ones given before. Words that are not plain words are skipped. */
    fun setOwnWords(list: Collection<String>) {
        val m = TreeMap<String, String>()
        for (raw in list) {
            val w = nfc(raw.trim())
            if (acceptable(w)) m.putIfAbsent(lower(w), w)
        }
        synchronized(this) {
            if (m == own) return
            own = m
            wordsVersion = VERSIONS.incrementAndGet()
        }
    }

    /** True if [word] (any case) is one of the user's own words ([setOwnWords]). */
    @Synchronized
    fun isOwnWord(word: String): Boolean = own.containsKey(lower(nfc(word)))

    /** [found] (learned words) with the user's own words of [ownPart] added: a word in both is offered at the higher of the two. */
    private fun withOwn(found: List<UserWord>, ownPart: Map<String, String>): List<UserWord> {
        if (ownPart.isEmpty()) return found
        val out = ArrayList<UserWord>(found.size + ownPart.size)
        val learned = HashSet<String>()
        for (w in found) {
            out += withOwnZipf(w)
            if (!w.inDictionary) learned += w.word
        }
        for ((k, form) in ownPart) if (k !in learned) out += UserWord(k, form, OWN_ZIPF, false)
        return out
    }

    /** A learned word that is one of the user's own too: at least [OWN_ZIPF], in the spelling they gave. */
    private fun withOwnZipf(w: UserWord): UserWord {
        val form = own[w.word] ?: return w
        return if (w.inDictionary) w else w.copy(form = form, zipf = maxOf(w.zipf, OWN_ZIPF))
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Maintenance

    /** Drops decayed entries and enforces the size caps. Called automatically while learning; also call before saving. */
    @Synchronized
    fun maintain() {
        changedOtherwise()
        enforceCaps(clock(), force = true)
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Serialisation

    /** The whole dictionary as a small UTF-8 text file (see [deserialize]). Safe to write to app-private storage. */
    @Synchronized
    fun serialize(): ByteArray {
        enforceCaps(clock(), force = true)
        val sb = StringBuilder()
        sb.append(HEADER).append('\n')
        for ((k, e) in words) {
            sb.append("W\t").append(k).append('\t').append(e.form).append('\t').append(fmt(e.weight)).append('\t')
                .append(e.lastDay).append('\t').append(if (e.inDictionary) 1 else 0).append('\t').append(e.caps)
                .append('\t').append(e.uses).append('\t').append(if (e.chosen) 1 else 0).append('\n')
        }
        for ((a, m) in bigrams) for ((b, e) in m) {
            sb.append("B\t").append(a).append('\t').append(b).append('\t').append(fmt(e.weight)).append('\t').append(e.lastDay).append('\n')
        }
        for ((k, day) in reverted) sb.append("R\t").append(k).append('\t').append(day).append('\n')
        for ((k, c) in nameContexts) {
            sb.append("N\t").append(k).append('\t').append(fmt(c.names)).append('\t').append(c.lastDay).append('\t').append(fmt(c.total)).append('\n')
        }
        // the user's corrections: older versions skip a line type they do not know
        for ((a, m) in fixes) for ((b, f) in m) {
            sb.append("C\t").append(a).append('\t').append(b).append('\t').append(fmt(f.weight)).append('\t').append(f.lastDay)
                .append('\t').append(f.rejects).append('\n')
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Replaces the contents with data produced by [serialize]. Unreadable lines are skipped; a file that does not start
     * with the right header is rejected with [IllegalArgumentException] and leaves the dictionary unchanged.
     * With [merge] the data is added to what is already here (the larger weight wins; a word chosen on either side stays
     * chosen).
     */
    @Synchronized
    fun load(bytes: ByteArray, merge: Boolean = false) {
        changedOtherwise()
        require(bytes.size <= MAX_FILE_BYTES) { "user dictionary file too large" }
        val lines = String(bytes, Charsets.UTF_8).lineSequence().iterator()
        require(lines.hasNext() && lines.next().trimEnd('\r') == HEADER) { "not a Kaon user dictionary" }
        if (!merge) clear()
        val today = clock()
        // a hostile or huge file must not grow the maps without bound while it is parsed: stop adding at twice the cap
        // (the weakest entries are dropped by enforceCaps afterwards)
        val wordRoom = config.maxWords * 2
        val bigramRoom = config.maxBigrams * 2
        var bigramsSeen = bigramCount
        while (lines.hasNext()) {
            val line = lines.next().trimEnd('\r')
            if (line.length > MAX_LINE) continue
            val f = line.split('\t')
            try {
                when (f[0]) {
                    "W" -> if (f.size >= 8 && words.size < wordRoom && acceptable(f[1]) && isKey(f[1])) {
                        val weight = f[3].toFloat()
                        if (weight.isFinite()) {
                            val form = if (lower(f[2]) == f[1]) nfc(f[2]) else f[1]
                            val e = Entry(
                                weight.coerceIn(0f, config.maxWeight), clampDay(f[4].toLong(), today), f[5] == "1", form,
                                f[6].toInt().coerceAtLeast(0), f[7].toInt().coerceAtLeast(0), chosen = f.getOrNull(8) == "1",
                            )
                            val old = words[f[1]]
                            if (old == null || old.weight < e.weight) words[f[1]] = e
                            // merged: a word the user chose (picked, swiped) on either side stays chosen, whichever weight wins
                            if (old != null && (old.chosen || e.chosen)) words[f[1]]?.chosen = true
                        }
                    }
                    "R" -> if (f.size >= 4 && reverted.size < config.maxReverted * 2) {
                        val key = revertedKey(f[1], f[2])
                        if (key != null) {
                            val day = clampDay(f[3].toLong(), today)
                            val old = reverted[key]
                            if (old == null || old < day) reverted[key] = day
                        }
                    }
                    "N" -> if (f.size >= 4 && nameContexts.size < MAX_NAME_CONTEXTS * 2 && acceptableInPair(f[1]) && isKey(f[1])) {
                        val names = f[2].toFloat()
                        // a line without the total was written before the total was kept: the names followed a word typed
                        // about [OLD_CONTEXT_TOTAL] times as often (an old context must not offer names after every word)
                        val total = if (f.size >= 5) f[4].toFloat() else names * OLD_CONTEXT_TOTAL
                        if (names.isFinite() && total.isFinite()) {
                            val n = names.coerceIn(0f, config.maxWeight)
                            val c = NameContext(n, total.coerceIn(n, config.maxWeight * NAME_TOTAL_ROOM), clampDay(f[3].toLong(), today))
                            val old = nameContexts[f[1]]
                            if (old == null || old.names < c.names) nameContexts[f[1]] = c
                        }
                    }
                    "C" -> if (f.size >= 5 && fixCount < config.maxCorrections * 2) {
                        val a = fixWord(f[1])
                        val b = fixWord(f[2])
                        val weight = f[3].toFloat()
                        if (a != null && b != null && a == f[1] && b == f[2] && a != b && weight.isFinite()) {
                            val fix = Fix(weight.coerceIn(0f, config.maxWeight), clampDay(f[4].toLong(), today), (f.getOrNull(5)?.toIntOrNull() ?: 0).coerceIn(0, MAX_REJECTS - 1))
                            val m = fixes.getOrPut(a) { HashMap() }
                            val old = m[b]
                            if (old == null) fixCount++
                            if (old == null || old.weight < fix.weight) m[b] = fix
                        }
                    }
                    "B" -> if (f.size >= 5 && bigramsSeen < bigramRoom && (f[1].isEmpty() || (acceptableInPair(f[1]) && isKey(f[1]))) && acceptableInPair(f[2]) && isKey(f[2])) {
                        val weight = f[3].toFloat()
                        if (weight.isFinite()) {
                            val m = bigrams.getOrPut(f[1]) { HashMap() }
                            val e = Entry(weight.coerceIn(0f, config.maxWeight), clampDay(f[4].toLong(), today), false, f[2], 0, 0)
                            val old = m[f[2]]
                            if (old == null) bigramsSeen++
                            if (old == null || old.weight < e.weight) m[f[2]] = e
                        }
                    }
                }
            } catch (_: RuntimeException) {
                // skip a damaged line
            }
        }
        bigrams.values.removeAll { it.isEmpty() }
        recount()
        dropWeakerOfReversePairs(today)
        enforceCaps(today, force = true)
        wordsVersion = VERSIONS.incrementAndGet()
    }

    /** A pair and its reverse never both stand (no loop), also when a file or a backup brings one: the stronger one stays. */
    private fun dropWeakerOfReversePairs(today: Long) {
        if (fixCount == 0) return
        for (a in fixes.keys.toList()) for (b in fixes[a]?.keys?.toList().orEmpty()) {
            val f = fixes[a]?.get(b) ?: continue
            val r = fixes[b]?.get(a) ?: continue
            val fw = effectiveFix(f, today)
            val rw = effectiveFix(r, today)
            // the stronger, then the more recent, then (a tie) the first in alphabetical order
            val keepThis = fw > rw || (fw == rw && (f.lastDay > r.lastDay || (f.lastDay == r.lastDay && a < b)))
            if (keepThis) removeFix(b, a) else removeFix(a, b)
        }
    }

    /** A day number from a file cannot be in the future (it would never decay) or absurdly old (the age would overflow). */
    private fun clampDay(day: Long, today: Long): Long = day.coerceIn(today - MAX_AGE_DAYS, today)

    /** Learned words, one per line, to share or back up as plain text. */
    @Synchronized
    fun exportWordList(): String = learnedWords().joinToString("\n")

    /** Adds words from a plain-text list (one per line) as if the user had taught them. Returns how many were added. */
    @Synchronized
    fun importWordList(text: String): Int {
        changedOtherwise()
        require(text.length <= MAX_FILE_BYTES) { "word list too large" }
        var n = 0
        val today = clock()
        for (line in text.lineSequence()) {
            if (words.size >= config.maxWords * 2) break
            val w = nfc(line.trim())
            if (!acceptable(w)) continue
            val key = lower(w)
            if (words.containsKey(key)) continue
            words[key] = Entry(config.learnThreshold.toFloat() + 1f, today, false, w, 0, 1)
            n++
        }
        enforceCaps(today)
        return n
    }

    // -----------------------------------------------------------------------------------------------------------------

    /** True if [k] is already in the form [lower] produces; lines whose key is not (written with other rules) are skipped. */
    private fun isKey(k: String): Boolean = lower(k) == k

    /** The key of a word: composed (NFC) and lower-cased with the dictionary's own rules, exactly as the engine does it. */
    private fun lower(word: String): String = nfc(word).lowercase(locale)

    private fun nfc(s: String): String =
        if (java.text.Normalizer.isNormalized(s, java.text.Normalizer.Form.NFC)) s else java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)

    /** Words in pairs may be one letter long ("I", "a"). */
    private fun acceptableInPair(word: String): Boolean =
        acceptable(word) || (word.length == 1 && Character.isLetter(word[0]))

    private fun acceptable(word: String): Boolean {
        if (word.length < 2 || word.length > config.maxWordLength) return false
        var letters = 0
        for (c in word) {
            when {
                Character.isLetter(c) -> letters++
                c == '\'' || c == '’' || c == '-' || c == '\u00b7' || Character.getType(c) == Character.NON_SPACING_MARK.toInt() ||
                    Character.getType(c) == Character.COMBINING_SPACING_MARK.toInt() -> Unit
                else -> return false
            }
        }
        // a closing apostrophe, hyphen or middle dot is a quote or a dash that ended the word, not part of it ("teachers'")
        val last = word[word.length - 1]
        if (last == '\'' || last == '’' || last == '-' || last == '\u00b7') return false
        return letters >= 2 && Character.isLetter(word[0])
    }

    private fun record(e: Entry, typed: String, atSentenceStart: Boolean = false) {
        // the capital the start of a sentence gives is not a vote for the word's case (see learnTypedWord)
        if (atSentenceStart && startCapital(typed)) return
        e.uses++
        // "NASA": typed in capitals on purpose, or caps lock on? Only an entry's first sighting is taken as its spelling; later
        // all-caps typing neither counts as a capital first letter nor changes the stored case
        val allCaps = typed.none { it.isLowerCase() } && typed.count { it.isUpperCase() } >= 2
        if (allCaps) {
            if (e.uses == 1 && !e.inDictionary) e.form = typed
            return
        }
        if (typed[0].isUpperCase() && typed.drop(1).none { it.isUpperCase() }) e.caps++
        val mixed = typed.drop(1).any { it.isUpperCase() } && typed.any { it.isLowerCase() } // "iPhone", "McDonald"
        val lower = typed.lowercase(locale)
        e.form = when {
            mixed -> typed
            e.caps * 2 > e.uses -> lower.replaceFirstChar { it.titlecase(locale) }
            else -> lower
        }
    }

    private fun noteSighting(key: String, s: Sighting) {
        sightings.remove(key)
        sightings[key] = s
        while (sightings.size > MAX_SIGHTINGS) sightings.remove(sightings.keys.first())
    }

    private fun touch(e: Entry, today: Long, add: Float) {
        e.weight = minOf(config.maxWeight, effective(e, today) + add)
        e.lastDay = today
    }

    private fun effective(e: Entry, today: Long): Float {
        val age = (today - e.lastDay).coerceAtLeast(0)
        if (age == 0L) return e.weight
        return e.weight * Math.pow(0.5, age.toDouble() / config.halfLifeDays).toFloat()
    }

    private fun toUserWord(key: String, e: Entry, today: Long): UserWord {
        val w = effective(e, today)
        val zipf = if (e.inDictionary) 0f else minOf(MAX_LEARNED_ZIPF, LEARNED_BASE_ZIPF + LEARNED_PER_LOG2 * log2(1f + w))
        return UserWord(key, e.form, zipf, e.inDictionary)
    }

    /**
     * The key of an undone correction: both words composed, lower-cased with the dictionary's rules, with the straight
     * apostrophe. Null if either is not a plain word (letters, apostrophes, hyphens, the middle dot), is empty or too long.
     */
    private fun revertedKey(typed: String, corrected: String): String? {
        val a = revertedWord(typed) ?: return null
        val b = revertedWord(corrected) ?: return null
        return a + '\t' + b
    }

    private fun revertedWord(word: String): String? {
        val w = lower(word.replace('\u2019', '\''))
        if (w.isEmpty() || w.length > config.maxWordLength) return null
        var letters = 0
        for (c in w) {
            when {
                Character.isLetter(c) -> letters++
                c == '\'' || c == '-' || c == '\u00b7' || Character.getType(c) == Character.NON_SPACING_MARK.toInt() ||
                    Character.getType(c) == Character.COMBINING_SPACING_MARK.toInt() -> Unit
                else -> return null
            }
        }
        return if (letters > 0) w else null
    }

    private fun enforceRevertedCap(today: Long = clock()) {
        reverted.entries.removeAll { today - it.value > config.revertedDays }
        if (reverted.size > config.maxReverted) {
            reverted.entries.sortedBy { it.value }.take(reverted.size - config.maxReverted).map { it.key }.forEach { reverted.remove(it) }
        }
    }

    private fun recount() {
        bigramCount = bigrams.values.sumOf { it.size }
    }

    private fun enforceCaps(today: Long, force: Boolean = false) {
        enforceRevertedCap(today)
        if (force) enforceFixCap(today)
        val over = words.size > config.maxWords || bigramCount > config.maxBigrams || pending.size > config.maxPending
        if (!over && !force) return
        // 1. drop decayed entries
        words.entries.removeAll { effective(it.value, today) < config.minWeight }
        for (m in bigrams.values) m.entries.removeAll { effective(it.value, today) < config.minWeight }
        bigrams.values.removeAll { it.isEmpty() }
        nameContexts.entries.removeAll { effectiveNames(it.value, today) < config.minWeight }
        if (nameContexts.size > MAX_NAME_CONTEXTS) {
            nameContexts.entries.sortedBy { effectiveNames(it.value, today) }.take(nameContexts.size - MAX_NAME_CONTEXTS).map { it.key }
                .forEach { nameContexts.remove(it) }
        }
        pending.entries.removeAll { today - it.value.lastDay > config.halfLifeDays }
        pendingBigrams.entries.removeAll { today - it.value.lastDay > config.halfLifeDays }
        recount()
        // 2. hard caps: evict the weakest
        if (words.size > config.maxWords) {
            val drop = words.entries.sortedBy { effective(it.value, today) }.take(words.size - config.maxWords).map { it.key }
            drop.forEach { words.remove(it) }
        }
        if (bigramCount > config.maxBigrams) {
            val all = bigrams.flatMap { (a, m) -> m.map { Triple(a, it.key, effective(it.value, today)) } }
            all.sortedBy { it.third }.take(bigramCount - config.maxBigrams).forEach { (a, b, _) -> bigrams[a]?.remove(b) }
            bigrams.values.removeAll { it.isEmpty() }
            recount()
        }
        if (pending.size > config.maxPending) {
            pending.entries.sortedBy { it.value.lastDay }.take(pending.size - config.maxPending).map { it.key }
                .forEach { pending.remove(it) }
        }
    }

    private fun fmt(f: Float): String = String.format(java.util.Locale.ROOT, "%.3f", f)

    private fun log2(x: Float): Float = (Math.log(x.toDouble()) / Math.log(2.0)).toFloat()

    companion object {
        private const val MILLIS_PER_DAY = 86_400_000L
        private const val HEADER = "KAON-USERDICT 1"
        private const val MAX_LINE = 400

        /** Larger than anything [serialize] writes at the default caps (a few hundred KB) by a wide margin. */
        const val MAX_FILE_BYTES = 4_000_000
        private const val MAX_AGE_DAYS = 36_500L
        const val MAX_BOOST = 1.6f
        private const val BOOST_PER_LOG2 = 0.55f
        private const val LEARNED_BASE_ZIPF = 3.4f
        private const val LEARNED_PER_LOG2 = 0.7f
        private const val MAX_LEARNED_ZIPF = 6.2f

        /** How often a word the user added by hand counts ([setOwnWords]): as a word learned from steady use, below the commonest words. */
        const val OWN_ZIPF = 5.0f

        /** Words names follow ([learnNameAfter]) that are kept; the weakest go first. */
        private const val MAX_NAME_CONTEXTS = 200

        /** Words assumed to have followed a word before anything was seen, so two names after "to" are not "always a name". */
        const val NAME_PRIOR = 4f

        /** Names are offered after a word only when at least this share of what follows it is a name. */
        const val MIN_NAME_SHARE = 0.2f

        /** How far the count of all words after a word may grow past the cap of a weight (it counts many more). */
        private const val NAME_TOTAL_ROOM = 8f

        /** A name context read from a file that did not keep the total: as if one word in five after it was a name. */
        private const val OLD_CONTEXT_TOTAL = 5f

        /** Hands out [wordsVersion]s: never the same twice in a process, also across dictionaries read again. */
        private val VERSIONS = java.util.concurrent.atomic.AtomicLong()

        /** A learned word typed this many times is one the user means, even if never picked (see [isConfirmedWord]). */
        const val CONFIRMED_USES = 8

        /** Undoing a kept correction this many times (with no fix of it in between) forgets it ([rejectCorrection]). */
        const val MAX_REJECTS = 2

        /** The learned words whose last sighting is remembered ([Sighting]): a fix by hand reaches back a word or two. */
        private const val MAX_SIGHTINGS = 8

        /**
         * True if [word] (lower case) becomes a word of [inDictionary] by replacing one letter by a neighbouring key's ([keys])
         * or by swapping two neighbouring letters: a slip of a real word rather than a word of its own.
         */
        fun oneSlipFrom(word: String, keys: KeyNeighbours, inDictionary: (String) -> Boolean): Boolean {
            val c = word.toCharArray()
            for (i in c.indices) {
                val orig = c[i]
                for (n in keys.of(orig)) {
                    if (n == orig) continue
                    c[i] = n
                    if (inDictionary(String(c))) return true
                }
                c[i] = orig
            }
            for (i in 0 until c.size - 1) {
                if (c[i] == c[i + 1]) continue
                val a = c[i]
                c[i] = c[i + 1]
                c[i + 1] = a
                val hit = inDictionary(String(c))
                c[i + 1] = c[i]
                c[i] = a
                if (hit) return true
            }
            return false
        }

        /**
         * True if [word] can be one of the user's own words ([setOwnWords]): a plain word as the learned words are (letters, with
         * apostrophes, hyphens or a middle dot inside, 2 to [Config.maxWordLength] characters, starting with a letter).
         */
        @JvmStatic
        fun isPlainWord(word: String, config: Config = Config()): Boolean = UserDictionary(config = config).acceptable(word.trim())

        /** Parses a file produced by [serialize] into a new dictionary. Throws [IllegalArgumentException] if invalid. */
        @JvmStatic
        fun deserialize(
            bytes: ByteArray,
            learningEnabled: Boolean = true,
            config: Config = Config(),
            locale: Locale = Locale.ROOT,
            clock: () -> Long = { System.currentTimeMillis() / MILLIS_PER_DAY },
        ): UserDictionary = UserDictionary(learningEnabled, config, locale, clock).also { it.load(bytes) }
    }
}
