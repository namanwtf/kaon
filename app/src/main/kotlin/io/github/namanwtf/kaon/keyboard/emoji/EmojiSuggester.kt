package io.github.namanwtf.kaon.keyboard.emoji

/**
 * Decides which emoji, if any, to suggest for the word being typed (or the word just finished) and the few words before it in
 * its sentence. Nothing here allocates per keystroke: the typed word is folded into a buffer and looked up by binary search in
 * [index] (single words) and [chat] (chat words and short phrases).
 *
 * Matching, best first:
 *  - a phrase of [chat] that ends with the word ("happy birthday", "going to sleep"): the earlier words exactly, the last one
 *    exactly or, while it is typed, from the letter the data allows (`p<n>`, at least the fourth, and never where the letters
 *    typed are a common word themselves: "have a good week" is not "weekend") when every phrase that starts like it leads to
 *    the same emoji ("happy birt");
 *  - a single chat word of [chat] ("omw", "hbd", "gym"), exactly or as a plural (English's "s", or the endings the data
 *    gives for its language);
 *  - a word of [index], exactly, as a plural ("hearts" finds "heart"), or, while it is typed, a prefix that the data allows
 *    (at least [PREFIX_MIN] letters, and no common word begins like it: "birthd" -> birthday, never "compa" -> compass);
 *  - a single word that begins another common word ("late": later, "hi": him, "cat": catch) is offered only after its space,
 *    not while it is typed;
 *  - a topic: an entry of [chat] marked as one ("tired", "raining", "gym") a few words back in the same sentence keeps its
 *    emoji offered ("so tired after work" still offers the sleepy face at its end); a plain word of [index] typed meanwhile
 *    gets its own emoji second, beside the topic's, while a chat word or phrase replaces the topic.
 * Nothing is matched just after a negation ("not tired", "don't love it"; a language's own come with its data, and its words
 * are folded as [EmojiWordIndex.wide] says), nor in a phrase that offers nothing (a blocking entry
 * of [chat]: "rain check" is not about rain, and its "rain" is no topic).
 *
 * Frequency: each word gets at most one offer (it stays while the word is typed and just after its space, also when the space
 * auto-corrected it, or when the same word comes back right after a moment with no word: a fold, a cancelled slide from
 * delete; and it may only get better, "birthd" to "birthday"), and an offer that was ignored is not made again in the same
 * sentence for the same word with the same emoji (a new sentence or message may have it again), though a word with an emoji of
 * its own still gets that one when the sentence's topic is held back. A word an emoji was taken for is not offered again.
 *
 * With [fewer] ("Fewer emoji suggestions") the rules are exactly those of Kaon 0.1.6 instead: single words only, no prefix in
 * the first word of a sentence and none under 5 letters, after a space only an exact match, never two words in a row, and
 * every ignored offer pushes the next one a word further away (up to six). All of this is memory only and starts again with
 * every field ([reset]).
 */
class EmojiSuggester(
    private val index: EmojiWordIndex,
    private val chat: EmojiWordIndex? = null,
    fewer: Boolean = false,
) {
    /** The suggested emoji, as positions in the emoji list, best first; valid for the first [count] entries after [update]. */
    val picks = IntArray(2)
    var count = 0
        private set

    /** Kaon 0.1.6's rarity rules ("Fewer emoji suggestions"). Switching starts the counting again. */
    var fewer: Boolean = fewer
        set(value) {
            if (field == value) return
            field = value
            reset()
        }

    /** How many offers were made since the field started: a new one is counted once, however long it stays (for measuring). */
    var offers = 0
        private set

    /** How the words of this language are folded, negated and made plural (see [EmojiWordIndex.wide]): English unless the data says otherwise. */
    private val wide = index.wide
    private val negations: Array<String> = index.negations ?: NEGATIONS
    private val plurals: Array<String> = index.plurals ?: ENGLISH_PLURALS

    private val buf = CharArray(TextFold.MAX_WORD)
    private val plural = CharArray(TextFold.MAX_WORD)
    private val last = CharArray(TextFold.MAX_WORD)
    private var lastLen = NO_WORD
    private var lastCompleted = false

    /** The number of the word at the cursor (words are numbered as they appear); the one a suggestion was last shown for; the one a suggestion was taken for. */
    private var seq = 0
    private var offerSeq = -100
    private var takenSeq = -100

    /** Suggestions shown since the last one that was taken (0.1.6 rules). */
    private var ignored = 0

    // ---- the sentence: the words before the one at the cursor, folded (a word that cannot be folded has length -1) ----
    private val sent = Array(SENTENCE_WORDS) { CharArray(TextFold.MAX_WORD) }
    private val sentLen = IntArray(SENTENCE_WORDS)
    private var sentCount = 0
    private val key = CharArray(KEY_MAX)

    // ---- the offer on show (the new rules) ----
    /** The word number the offer belongs to (for a topic, the word that named it), its first emoji, and the entry it came from. */
    private var offerAnchor = -100
    private var offerEmoji = -1
    private val offerKey = CharArray(KEY_MAX)
    private var offerKeyLen = 0
    private var offerTaken = false
    private var takenAnchor = -100
    private var shownBefore = -100

    /** The topic of the sentence ([findTopic]): its emoji, the word number that named it, and its entry. */
    private var topicFirst = -1
    private var topicSecond = -1
    private var topicAnchor = -100
    private val topicKey = CharArray(KEY_MAX)
    private var topicKeyLen = 0

    /**
     * For an offer made for a beginning ("birthd", "happy birthd"): the entry of the whole word ([complIx], [complPos]), else
     * null, and which of the [picks] it belongs to ([complSlot]: the word's own emoji, second when a topic leads).
     */
    private var complIx: EmojiWordIndex? = null
    private var complPos = -1
    private var complSlot = 0

    /**
     * Fingerprints (not the words) of the sentence and word of the last two updates, and of those before the last moment with
     * no word: when one of them comes back right after such a moment (the keyboard view was rebuilt by a fold or a rotation, a
     * slide from delete was cancelled and gave back the letter its touch-down deleted), it is the same word, with the same
     * offer, not a new one.
     */
    private var lastHash = 0L
    private var prevHash = 0L
    private var gapHash = 0L
    private var gapHash2 = 0L

    /** What [match] found: the entry ([matchKey], [matchKeyLen]). */
    private val matchKey = CharArray(KEY_MAX)
    private var matchKeyLen = 0
    private var matchFromChat = false

    /** [match] met a phrase that offers nothing ("rain check"), or the word being typed may still become one: no topic either. */
    private var blocked = false

    /**
     * The typing state changed: [word] is being typed ([completed] false) or was just finished by a space ([completed] true), or is
     * empty when there is no word at the cursor; [startsSentence]: no word before it in its sentence; [sentence]: the words before
     * it in its sentence, oldest first (a few are enough). Returns the number of emoji to suggest (also in [count] and [picks]).
     */
    fun update(word: CharSequence, completed: Boolean, startsSentence: Boolean, sentence: List<String> = NO_WORDS): Int {
        if (fewer) return update016(word, completed, startsSentence)
        count = 0
        complIx = null
        complSlot = 0
        if (word.isEmpty()) {
            if (lastLen != NO_WORD) {
                gapHash = lastHash
                gapHash2 = prevHash
            }
            lastHash = 0L
            prevHash = 0L
            lastLen = NO_WORD
            forgetWords()
            return 0
        }
        val newSentence = loadSentence(if (startsSentence) NO_WORDS else sentence)
        val n = fold(word, buf)
        if (n < 0) {
            gapHash = 0L
            gapHash2 = 0L
            lastHash = 0L
            prevHash = 0L
            if (lastLen != UNFOLDABLE || newSentence) newWord()
            lastLen = UNFOLDABLE
            lastCompleted = completed
            return offerTopic()
        }
        val h = contextHash(n, completed)
        val resumed = lastLen == NO_WORD && h != 0L && (h == gapHash || h == gapHash2)
        gapHash = 0L
        gapHash2 = 0L
        prevHash = lastHash
        lastHash = h
        // the space after a word finishes that word, also when it auto-corrected it ("birthdy" to "birthday")
        val finishing = completed && !lastCompleted && lastLen != NO_WORD
        if (resumed) {
            findTopic() // the same word as before the moment with no word: its number and its offer stay
        } else if (newSentence || !(finishing || sameWordAsLast(n))) {
            newWord()
            // an offer passed by is held back for the rest of its sentence only
            if (startsSentence) offerKeyLen = -1
        }
        lastLen = n
        lastCompleted = completed
        System.arraycopy(buf, 0, last, 0, n)
        if (seq == takenSeq) return 0
        val c = match(n, completed)
        if (c == 0) return if (blocked) 0 else offerTopic()
        if (!matchFromChat && topicFirst >= 0 && topicAnchor != takenAnchor) {
            // a plain word inside a sentence with a topic: the topic first, the word's own emoji beside it ("so tired after
            // work": the sleepy face, then the briefcase), so that the topic stays offered for its five words
            val own = picks[0]
            val ownSecond = if (c > 1) picks[1] else -1
            picks[0] = topicFirst
            var k = 1
            val second = if (own != topicFirst) own else topicSecond
            if (second >= 0 && second != topicFirst) {
                picks[1] = second
                k = 2
            }
            // a beginning's completion goes with the word's own emoji only ("so tired after the birthd": the cake finishes
            // "birthday", the sleepy face inserts after the word as typed)
            complSlot = if (own == topicFirst) 0 else if (k == 2 && picks[1] == own) 1 else -1
            val r = offer(topicAnchor, topicFirst, topicKey, topicKeyLen, k)
            if (r > 0) return r
            // the topic was passed by in this sentence: the word's own emoji alone
            picks[0] = own
            val c2 = if (ownSecond >= 0) { picks[1] = ownSecond; 2 } else 1
            complSlot = 0
            return offer(seq, own, matchKey, matchKeyLen, c2)
        }
        return offer(seq, picks[0], matchKey, matchKeyLen, c)
    }

    private fun newWord() {
        seq++
        findTopic()
    }

    /** Shows the topic of the sentence, if there is one that was not taken; else nothing. */
    private fun offerTopic(): Int {
        if (topicFirst < 0 || topicAnchor == takenAnchor) return 0
        picks[0] = topicFirst
        var c = 1
        if (topicSecond >= 0 && topicSecond != topicFirst) {
            picks[1] = topicSecond
            c = 2
        }
        return offer(topicAnchor, topicFirst, topicKey, topicKeyLen, c)
    }

    /**
     * The light back-off: an offer that goes on (the same word, or the same topic) stays; a new one is made unless the offer
     * before it was ignored and was the same entry with the same emoji.
     */
    private fun offer(anchor: Int, emoji: Int, k: CharArray, kLen: Int, c: Int): Int {
        if (anchor != offerAnchor) {
            if (!offerTaken && emoji == offerEmoji && kLen == offerKeyLen && same(k, offerKey, kLen)) return 0
            // a topic that comes back after the word in between had an emoji of its own is the same offer, not a new one
            if (anchor != shownBefore) offers++
            shownBefore = offerAnchor
            offerAnchor = anchor
            offerTaken = false
        }
        offerEmoji = emoji
        System.arraycopy(k, 0, offerKey, 0, kLen)
        offerKeyLen = kLen
        count = c
        return c
    }

    /** Finds the best match for the word of [n] folded characters in [buf] (see the class comment); 0 for none. */
    private fun match(n: Int, completed: Boolean): Int {
        blocked = false
        val ch = chat
        if (ch != null) {
            // phrases, longest first, then a single chat word
            for (k in minOf(PHRASE_WORDS, sentCount + 1) downTo 2) {
                val keyLen = buildKey(k, n)
                if (keyLen < 0 || negatedBefore(sentCount - (k - 1))) continue
                val p = ch.find(key, keyLen)
                if (p >= 0) {
                    if (!ch.blocks(p)) return take(ch, p)
                    blocked = true
                    return 0
                }
                if (!completed && blockerAhead(ch, keyLen)) {
                    blocked = true
                    return 0
                }
                if (!completed && n >= PHRASE_PREFIX_MIN) {
                    val q = uniquePhrase(ch, keyLen, n)
                    if (q >= 0) {
                        val c = take(ch, q)
                        complIx = ch
                        complPos = q
                        return c
                    }
                }
            }
            if (negatedBefore(sentCount)) return 0
            val p = ch.find(buf, n)
            if (p >= 0) return if (!completed && ch.waits(p)) 0 else take(ch, p)
            val q = findPlural(ch, n)
            if (q >= 0) return take(ch, q)
        } else if (negatedBefore(sentCount)) return 0
        // a word that begins another common word ("late", later) waits for its space
        val p = index.find(buf, n)
        if (p >= 0) return if (!completed && index.waits(p)) 0 else take(index, p)
        val q = findPlural(index, n)
        if (q >= 0) return take(index, q)
        if (!completed && n >= PREFIX_MIN) {
            val e = uniquePrefix(n, PREFIX_MIN)
            if (e >= 0) {
                // the entry is the whole word it leads to ("pizza" for "pizz"), so that a second "pizz" is the same offer
                val at = index.lowerBound(buf, n)
                take(index, at)
                picks[0] = e
                complIx = index
                complPos = at
                return 1
            }
        }
        return 0
    }

    /**
     * The entry of [ix] for the word in [buf] without one of the language's plural endings ("hearts" finds "heart": an ending
     * of at least three letters before it), or -1.
     */
    private fun findPlural(ix: EmojiWordIndex, n: Int): Int {
        for (e in plurals) {
            val m = n - e.length
            if (m < 3 || !endsWith(buf, n, e)) continue
            System.arraycopy(buf, 0, plural, 0, m)
            val q = ix.find(plural, m)
            if (q >= 0) return q
        }
        return -1
    }

    /** Folds a typed word the way this language's lists are written. */
    private fun fold(word: CharSequence, out: CharArray): Int =
        if (wide) TextFold.foldWideInto(word, out) else TextFold.foldInto(word, out)

    /** The emoji of entry [p] of [ix] into [picks], the entry into [matchKey]; returns how many. */
    private fun take(ix: EmojiWordIndex, p: Int): Int {
        picks[0] = ix.firstEmoji(p)
        var c = 1
        val s = ix.secondEmoji(p)
        if (s >= 0 && s != picks[0]) {
            picks[1] = s
            c = 2
        }
        matchFromChat = ix === chat
        val w = ix.word(p)
        val len = minOf(w.length, KEY_MAX)
        for (i in 0 until len) matchKey[i] = w[i]
        matchKeyLen = len
        return c
    }

    /** The key of the last [k] words: the last k - 1 words of the sentence and the word in [buf], joined by spaces; -1 when one of them cannot be folded. */
    private fun buildKey(k: Int, n: Int): Int {
        var len = 0
        for (j in sentCount - (k - 1) until sentCount) {
            val l = sentLen[j]
            if (l <= 0 || len + l + 1 > KEY_MAX) return -1
            System.arraycopy(sent[j], 0, key, len, l)
            len += l
            key[len++] = ' '
        }
        if (len + n > KEY_MAX) return -1
        System.arraycopy(buf, 0, key, len, n)
        return len + n
    }

    /**
     * The one entry of [ix] whose last word starts like the end of [key] (and whose other words are the key's), when all of them
     * lead to the same emoji and allow their last word from its first [n] letters (`p<n>` in the data: no common word starts like
     * it, the typed letters included); else -1.
     */
    private fun uniquePhrase(ix: EmojiWordIndex, keyLen: Int, n: Int): Int {
        val start = ix.lowerBound(key, keyLen)
        var found = -1
        var k = 0
        while (ix.hasPrefix(start + k, key, keyLen)) {
            val at = start + k
            if (++k > MAX_PREFIX_WORDS) return -1
            if (ix.word(at).indexOf(' ', keyLen) >= 0) continue // a longer phrase: more words to come
            val from = ix.prefixFrom(at)
            if (from == 0 || from > n) return -1
            if (found == -1) found = at else if (ix.firstEmoji(at) != ix.firstEmoji(found)) return -1
        }
        return found
    }

    /** Whether a phrase that offers nothing starts like [key] (the word being typed may still become it: "rain ch"). */
    private fun blockerAhead(ix: EmojiWordIndex, keyLen: Int): Boolean {
        var at = ix.lowerBound(key, keyLen)
        var k = 0
        while (ix.hasPrefix(at, key, keyLen) && k++ < MAX_PREFIX_WORDS) {
            if (ix.blocks(at)) return true
            at++
        }
        return false
    }

    /** Whether one of the two words of the sentence before position [from] is a negation ("not", "don't", "never"...). */
    private fun negatedBefore(from: Int): Boolean {
        for (j in maxOf(0, from - 2) until from) if (j < sentCount && isNegation(sent[j], sentLen[j])) return true
        return false
    }

    private fun isNegation(w: CharArray, len: Int): Boolean {
        if (len <= 0) return false
        for (x in negations) if (x.length == len && startsWith(x, w, len)) return true
        return false
    }

    /**
     * The topic of the sentence: the newest entry of [chat] marked as a topic that ends at one of the last [TOPIC_WORDS] words
     * before the cursor and is not negated. Worked out once per word, not per keystroke.
     */
    private fun findTopic() {
        topicFirst = -1
        topicSecond = -1
        val ch = chat ?: return
        // words from this one on are part of a phrase that offers nothing ("rain check"): no topic among them
        var blockedFrom = Int.MAX_VALUE
        for (end in sentCount - 1 downTo maxOf(0, sentCount - TOPIC_WORDS)) {
            if (sentLen[end] <= 0) continue
            for (k in minOf(PHRASE_WORDS, end + 1) downTo 2) {
                val len = sentenceKey(end, k)
                if (len < 0) continue
                val p = ch.find(key, len)
                if (p >= 0 && ch.blocks(p)) blockedFrom = minOf(blockedFrom, end - k + 1)
            }
            if (end >= blockedFrom) continue
            for (k in minOf(PHRASE_WORDS, end + 1) downTo 1) {
                val len = sentenceKey(end, k)
                if (len < 0) continue
                val p = ch.find(key, len)
                if (p < 0 || !ch.isTopic(p) || negatedBefore(end - k + 1)) continue
                topicFirst = ch.firstEmoji(p)
                topicSecond = ch.secondEmoji(p)
                // the word that named it: as many words back as it stands before the word at the cursor
                topicAnchor = seq - (sentCount - end)
                System.arraycopy(key, 0, topicKey, 0, len)
                topicKeyLen = len
                return
            }
        }
    }

    /** The key of the [k] words of the sentence that end at position [end], into [key]; its length, or -1. */
    private fun sentenceKey(end: Int, k: Int): Int {
        var len = 0
        for (j in end - k + 1..end) {
            val l = sentLen[j]
            if (l <= 0 || len + l + 1 > KEY_MAX) return -1
            if (len > 0) key[len++] = ' '
            System.arraycopy(sent[j], 0, key, len, l)
            len += l
        }
        return len
    }

    /** A 64-bit FNV-1a fingerprint of the sentence, the word of [n] folded characters in [buf] and [completed]. */
    private fun contextHash(n: Int, completed: Boolean): Long {
        var h = FNV_OFFSET
        for (i in 0 until sentCount) {
            val l = sentLen[i]
            for (j in 0 until l) h = (h xor sent[i][j].code.toLong()) * FNV_PRIME
            h = (h xor (if (l < 0) 1L else 32L)) * FNV_PRIME
        }
        for (j in 0 until n) h = (h xor buf[j].code.toLong()) * FNV_PRIME
        h = (h xor (if (completed) 2L else 3L)) * FNV_PRIME
        return if (h == 0L) 1L else h
    }

    /** Folds [words] (the words before the cursor in its sentence, at most the last [SENTENCE_WORDS]); returns whether they changed. */
    private fun loadSentence(words: List<String>): Boolean {
        val from = maxOf(0, words.size - SENTENCE_WORDS)
        val count = words.size - from
        var changed = count != sentCount
        for (i in 0 until count) {
            val w = words[from + i]
            val n = fold(w, buf)
            val len = if (n < 0) -1 else n
            if (!changed && (len != sentLen[i] || (len > 0 && !same(buf, sent[i], len)))) changed = true
            if (len > 0) System.arraycopy(buf, 0, sent[i], 0, len)
            sentLen[i] = len
        }
        sentCount = count
        return changed
    }

    // ---- Kaon 0.1.6 ("Fewer emoji suggestions") ----

    private fun update016(word: CharSequence, completed: Boolean, startsSentence: Boolean): Int {
        count = 0
        if (word.isEmpty()) {
            lastLen = NO_WORD
            forgetWords()
            return 0
        }
        val n = fold(word, buf)
        if (n < 0) {
            // something that is not a plain word ("e-mail", "a/b"): it counts as one word, whatever its length
            if (lastLen != UNFOLDABLE) seq++
            lastLen = UNFOLDABLE
            lastCompleted = completed
            return 0
        }
        if (!sameWordAsLast(n)) seq++
        lastLen = n
        lastCompleted = completed
        System.arraycopy(buf, 0, last, 0, n)
        if (n < 2 || seq == takenSeq) return 0
        // the word that was offered something keeps it while it is typed and after its space; a new word needs distance
        val gap = BASE_GAP + (ignored - 1).coerceIn(0, MAX_EXTRA_GAP) + if (completed) 1 else 0
        val allowNew = seq == offerSeq || seq - offerSeq >= gap
        return match016(n, completed, startsSentence, allowNew)
    }

    /**
     * Whether the word of [n] folded characters in [buf] is the word the last call was about: the same one still being typed (it
     * grew or shrank), finished by its space, or reopened by a backspace. A word that merely starts like the one before it, after
     * its space, is a new word.
     */
    private fun sameWordAsLast(n: Int): Boolean {
        val m = lastLen
        if (m < 0) return false
        if (lastCompleted && n != m) return false
        val k = minOf(n, m)
        for (i in 0 until k) if (buf[i] != last[i]) return false
        return true
    }

    private fun match016(n: Int, completed: Boolean, startsSentence: Boolean, allowNew: Boolean): Int {
        var p = index.find(buf, n)
        if (p < 0) p = findPlural(index, n)
        var c = 0
        if (p >= 0) {
            picks[0] = index.firstEmoji(p)
            c = 1
            val s = index.secondEmoji(p)
            if (s >= 0 && s != picks[0]) {
                picks[1] = s
                c = 2
            }
        } else if (!completed && !startsSentence && n >= PREFIX_MIN_016) {
            val e = uniquePrefix(n, PREFIX_MIN_016)
            if (e >= 0) {
                picks[0] = e
                c = 1
            }
        }
        if (c == 0 || !allowNew) return 0
        if (seq != offerSeq) {
            // a new offer: counted as not taken until it is
            offerSeq = seq
            ignored++
            offers++
        }
        count = c
        return c
    }

    /** The one emoji all the words of [index] that start with the typed prefix lead to, or -1. */
    private fun uniquePrefix(n: Int, min: Int): Int {
        if (n < min) return -1
        val start = index.lowerBound(buf, n)
        var emoji = -1
        var k = 0
        while (index.hasPrefix(start + k, buf, n)) {
            if (++k > MAX_PREFIX_WORDS) return -1
            val at = start + k - 1
            val from = index.prefixFrom(at)
            if (from == 0 || from > n) return -1
            val e = index.firstEmoji(at)
            if (emoji == -1) emoji = e else if (e != emoji) return -1
        }
        return emoji
    }

    /**
     * The whole word the shown emoji was offered for when only its beginning is typed ("birthday" while "birthd" is typed, the
     * last word of "happy birthday" while "happy birt" is), so that taking the emoji finishes the word; null when the word is
     * complete. Valid after an [update] that offered something; allocates (for a tap, not for a keystroke).
     */
    fun completion(slot: Int = 0): String? {
        val ix = complIx ?: return null
        if (count == 0 || slot != complSlot) return null
        val w = ix.word(complPos)
        return w.substring(w.lastIndexOf(' ') + 1)
    }

    /** One of the suggested emoji was inserted. */
    fun chosen() {
        complIx = null
        ignored = 0
        takenSeq = seq
        offerTaken = true
        takenAnchor = offerAnchor
        count = 0
    }

    /** Wipes the words kept from the field (the sentence, the word, the entries), so none outlives its field. */
    private fun forgetWords() {
        for (a in sent) a.fill('\u0000')
        sentLen.fill(0)
        sentCount = 0
        buf.fill('\u0000')
        plural.fill('\u0000')
        last.fill('\u0000')
        key.fill('\u0000')
        matchKey.fill('\u0000')
        matchKeyLen = 0
        topicKey.fill('\u0000')
        topicKeyLen = 0
        topicFirst = -1
        topicSecond = -1
    }

    /**
     * Whether nothing typed in the field is kept (for tests): the sentence, the word and the keys built from them. (Which entry of
     * the data was offered last, a word of Kaon's own list, is kept until the field ends, for the back-off.)
     */
    internal val holdsNoWords: Boolean
        get() = sentCount == 0 && sent.all { a -> a.all { it == '\u0000' } } && buf.all { it == '\u0000' } &&
            plural.all { it == '\u0000' } && last.all { it == '\u0000' } && key.all { it == '\u0000' }

    /** A new field: nothing is remembered. */
    fun reset() {
        forgetWords()
        offerKey.fill('\u0000')
        count = 0
        complIx = null
        complSlot = 0
        lastHash = 0L
        prevHash = 0L
        gapHash = 0L
        gapHash2 = 0L
        lastLen = NO_WORD
        lastCompleted = false
        seq = 0
        offerSeq = -100
        takenSeq = -100
        ignored = 0
        sentCount = 0
        offerAnchor = -100
        offerEmoji = -1
        offerKeyLen = 0
        offerTaken = false
        takenAnchor = -100
        shownBefore = -100
        topicFirst = -1
        topicSecond = -1
        topicAnchor = -100
    }

    private companion object {
        const val NO_WORD = -1
        const val FNV_OFFSET = -3750763034362895579L
        const val FNV_PRIME = 1099511628211L
        const val UNFOLDABLE = -2
        const val BASE_GAP = 2
        const val MAX_EXTRA_GAP = 4
        const val PREFIX_MIN = 4
        const val PREFIX_MIN_016 = 5
        const val MAX_PREFIX_WORDS = 8

        /** Words of a phrase at most (as in tools/emoji/build_emoji.py), and the letters of its last word typed before it is offered (a shorter last word only when it is complete). */
        const val PHRASE_WORDS = 4
        const val PHRASE_PREFIX_MIN = 4

        /** Words of the sentence kept, and how far back a topic is looked for. */
        const val SENTENCE_WORDS = 5
        const val TOPIC_WORDS = 5
        const val KEY_MAX = PHRASE_WORDS * (TextFold.MAX_WORD + 1)

        val NO_WORDS: List<String> = emptyList()

        /** English's one plural ending (a language's own come with its data). */
        val ENGLISH_PLURALS = arrayOf("s")

        /** Folded words after which nothing is offered ("not tired", "don't love"). */
        val NEGATIONS = arrayOf(
            "not", "no", "never", "dont", "didnt", "doesnt", "isnt", "wasnt", "arent", "werent", "cant", "couldnt", "wont",
            "wouldnt", "shouldnt", "havent", "hasnt", "hadnt", "aint", "without", "hardly", "nor",
        )

        fun same(a: CharArray, b: CharArray, len: Int): Boolean {
            for (i in 0 until len) if (a[i] != b[i]) return false
            return true
        }

        fun endsWith(buf: CharArray, n: Int, e: String): Boolean {
            val from = n - e.length
            for (i in e.indices) if (buf[from + i] != e[i]) return false
            return true
        }

        fun startsWith(w: String, buf: CharArray, len: Int): Boolean {
            for (i in 0 until len) if (w[i] != buf[i]) return false
            return true
        }
    }
}
