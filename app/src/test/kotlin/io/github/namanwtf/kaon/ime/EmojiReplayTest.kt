package io.github.namanwtf.kaon.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import io.github.namanwtf.kaon.keyboard.emoji.EmojiList
import io.github.namanwtf.kaon.keyboard.emoji.EmojiSuggester
import io.github.namanwtf.kaon.keyboard.emoji.EmojiTestSupport
import io.github.namanwtf.kaon.keyboard.emoji.EmojiWordIndex
import java.io.File
import java.io.InputStreamReader
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Replays a few hundred chat messages (src/test/resources/emoji/chat_replay_en.txt, written for Kaon) letter by letter through
 * the real [InputLogic] and the emoji suggestions, the way the keyboard runs them, and measures how often an emoji is offered,
 * how often the offer fits the message, and how many offers do not (the user taps none of them: the most offers there can be).
 * Kaon 0.1.6's rules ("Fewer emoji suggestions") and the new ones are measured on the same messages.
 */
class EmojiReplayTest {
    private val list: EmojiList = EmojiTestSupport.realList()
    private val index: EmojiWordIndex = EmojiTestSupport.realIndex(list)
    private val chat: EmojiWordIndex = EmojiTestSupport.file("chat_en.txt").inputStream().use {
        EmojiWordIndex.parse(InputStreamReader(it, Charsets.UTF_8), list.setHash, list.entries.size)
    } ?: error("chat_en.txt does not fit emoji.txt")

    private class Message(val text: String, val fits: Set<String>)

    private val messages: List<Message> = File("src/test/resources/emoji/chat_replay_en.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("# ") }
        .map { line ->
            val tab = line.indexOf('\t')
            if (tab < 0) Message(line.trim(), emptySet())
            else Message(line.substring(0, tab).trim(), line.substring(tab + 1).split(' ').filter { it.isNotBlank() }.map(::plain).toSet())
        }

    /** An emoji without its variation selector, so that "☀️" and "☀" are the same. */
    private fun plain(e: String) = e.replace("️", "")

    class Result(
        val messages: Int,
        val words: Int,
        val offers: Int,
        val fitting: Int,
        val falseOffers: Int,
        val withFit: Int,
        val hits: Int,
        val screens: List<String>,
        /** Words and offers in the messages that call for no emoji (everyday chat). */
        val plainWords: Int,
        val plainOffers: Int,
        val plainMessages: Int,
        /** The messages (by number) that call for an emoji and got a fitting one. */
        val hitMessages: Set<Int>,
    ) {
        val offersPer100 get() = offers * 100.0 / words
        val falsePer100 get() = falseOffers * 100.0 / words
        val fitShare get() = if (offers == 0) 0.0 else fitting * 100.0 / offers
        val hitRate get() = hits * 100.0 / withFit
        val messagesPerOffer get() = if (offers == 0) Double.POSITIVE_INFINITY else messages.toDouble() / offers
        override fun toString() = "messages=$messages words=$words offers=$offers (%.1f per 100 words, one per %.1f messages) fitting=$fitting (%.0f%%) false=$falseOffers (%.1f per 100 words) hit=$hits of $withFit messages that call for one (%.0f%%); in the $plainMessages messages that call for none: $plainOffers offers in $plainWords words (%.1f per 100 words, one per %.1f messages)"
            .format(offersPer100, messagesPerOffer, fitShare, falsePer100, hitRate, plainOffers * 100.0 / plainWords, plainMessages.toDouble() / plainOffers.coerceAtLeast(1))
    }

    /** Types every message letter by letter, one chat field for all of them (as a chat app keeps its field after sending). */
    /** Prints every offer and every miss (run with -Dkaon.emojiReplayDebug). */
    private val debug = System.getProperty("kaon.emojiReplayDebug") != null

    fun replay(fewer: Boolean, screenOf: Set<Int> = emptySet(), freshFields: Boolean = false): Result {
        var suggester = EmojiSuggester(index, chat, fewer)
        var shownNow: List<String> = emptyList()
        val listener = object : InputLogic.Listener {
            override fun onSuggestions(candidates: List<Candidate>) {}
            override fun onAutoShift(shift: AutoShift) {}
            override fun onEmojiContext(word: String, completed: Boolean, startsSentence: Boolean, sentence: List<String>) {
                val n = suggester.update(word, completed, startsSentence, sentence)
                shownNow = (0 until n).map { list.entries[suggester.picks[it]].text }
            }
        }
        val logic = InputLogic(StubSuggestionProvider(), listener) { 0L }.also { it.config.emojiContext = true }
        val profile = InputProfile.from(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_UNSPECIFIED, null, 0)
        var words = 0
        var offers = 0
        var fitting = 0
        var falseOffers = 0
        var withFit = 0
        var hits = 0
        val screens = ArrayList<String>()
        var plainWords = 0
        var plainOffers = 0
        var plainMessages = 0
        val hitMessages = HashSet<Int>()
        for ((mi, m) in messages.withIndex()) {
            if (freshFields) suggester = EmojiSuggester(index, chat, fewer)
            val ed = FakeTextEditor()
            logic.startInput(ed, profile)
            shownNow = emptyList()
            // the emoji shown during each offer of this message (an offer may get better while its word grows)
            val offerSets = ArrayList<MutableSet<String>>()
            var lastOffers = suggester.offers
            val screen = StringBuilder()
            fun look() {
                if (suggester.offers != lastOffers) {
                    if (debug) println("EMOJI-OFFER ${if (fewer) "old" else "new"} [${ed.text}] -> ${shownNow.joinToString(" ")} ${if (shownNow.any { plain(it) in m.fits }) "FIT" else "NO"}")
                    repeat(suggester.offers - lastOffers) { offerSets.add(LinkedHashSet()) }
                    lastOffers = suggester.offers
                }
                if (shownNow.isNotEmpty() && offerSets.isNotEmpty()) offerSets.last().addAll(shownNow.map(::plain))
            }
            fun snap() {
                if (mi in screenOf) screen.append("    ").append(ed.text.toString().padEnd(42)).append(" | bar: ").append(shownNow.joinToString(" ").ifEmpty { "-" }).append('\n')
            }
            for ((ci, ch) in m.text.withIndex()) {
                if (ch == ' ') logic.onSpace() else logic.onText(ch.toString())
                look()
                // a screen at the end of each word (its last letter), and at the end of the message
                val next = m.text.getOrNull(ci + 1)
                if (ch.isLetterOrDigit() && (next == null || !(next.isLetterOrDigit() || next == '\'' || next == '’'))) snap()
                else if (next == null) snap()
            }
            val w = m.text.split(' ').count { w -> w.any { it.isLetterOrDigit() } }
            words += w
            if (m.fits.isEmpty()) {
                plainMessages++
                plainWords += w
                plainOffers += offerSets.size
            }
            offers += offerSets.size
            val fit = offerSets.count { s -> s.any { it in m.fits } }
            fitting += fit
            falseOffers += offerSets.size - fit
            if (m.fits.isNotEmpty()) {
                withFit++
                if (fit > 0) { hits++; hitMessages += mi } else if (debug) println("EMOJI-MISS ${if (fewer) "old" else "new"} ${m.text}")
            }
            if (mi in screenOf) screens += "\"${m.text}\" (fits: ${m.fits.joinToString(" ").ifEmpty { "none" }})\n$screen"
        }
        return Result(messages.size, words, offers, fitting, falseOffers, withFit, hits, screens, plainWords, plainOffers, plainMessages, hitMessages)
    }

    @Test
    fun theNewRulesOfferMoreFittingEmojiAndStayCalm() {
        val before = replay(fewer = true)
        val after = replay(fewer = false)
        println("EMOJI-REPLAY 0.1.6 (Fewer emoji suggestions on): $before")
        println("EMOJI-REPLAY new rules (default):                $after")
        assertTrue(messages.size >= 300, "a few hundred messages: ${messages.size}")
        assertTrue(after.hitRate >= before.hitRate + 25, "the new rules find a fitting emoji for many more messages: $before / $after")
        assertTrue(after.fitShare >= 80, "most offers fit the message: $after")
        assertTrue(after.falsePer100 <= before.falsePer100, "no more offers that do not fit than before: $before / $after")
        // calm: in everyday chat that calls for no emoji, an offer every few messages at most, and not more often than in 0.1.6
        val plainPer100 = after.plainOffers * 100.0 / after.plainWords
        assertTrue(plainPer100 <= before.plainOffers * 100.0 / before.plainWords, "more offers in plain chat than 0.1.6: $before / $after")
        assertTrue(after.plainMessages >= 4 * after.plainOffers, "an offer every few plain messages at most: $after")
        // the owner's kinds of message: those whose fitting emoji include the kind's emoji
        for ((kind, emoji) in OWNER_KINDS) {
            val of = messages.indices.filter { plain(emoji) in messages[it].fits }
            if (of.isEmpty()) continue
            println("EMOJI-KIND %-22s %3d messages: 0.1.6 %3d%%, new %3d%%".format(kind, of.size, of.count { it in before.hitMessages } * 100 / of.size, of.count { it in after.hitMessages } * 100 / of.size))
        }
    }

    private companion object {
        val OWNER_KINDS = listOf(
            "birthday" to "🎂", "sleep, tired" to "😴", "morning" to "☀️", "thanks" to "🙏", "love" to "❤️", "congratulations" to "🎉",
            "missing someone" to "🥺", "on my way" to "🚗", "see you" to "👋", "get well" to "🤒", "sad" to "😢", "funny" to "😂",
            "food, hungry" to "🍽️", "christmas" to "🎄", "new year" to "🎆", "luck" to "🍀", "sorry" to "😔", "cheers" to "🍻",
            "rain" to "🌧️", "coffee" to "☕", "gym, workout" to "💪",
        )
    }

    @Test
    fun theOwnersExamples() {
        // each message in a field of its own: in one field, an offer the user passed by is not made again straight away
        val screens = replay(fewer = false, screenOf = messages.indices.toSet(), freshFields = true).screens
        val byText = messages.map { it.text }.zip(screens).toMap()
        for (t in listOf("happy birthday bro", "Good night", "Going to sleep now", "I'm going to bed", "so tired today", "I'm really tired after work", "Thank you so much", "I love you", "On my way", "Merry Christmas", "Happy new year", "good luck with the interview", "it's raining again", "going to the gym")) {
            val s = byText[t] ?: error("no message \"$t\" in the replay set")
            assertTrue(s.lines().any { "| bar: -" !in it && "| bar:" in it }, "no emoji while typing \"$t\":\n$s")
        }
    }

    @Test
    fun printScreens() {
        val pick = listOf(
            "happy birthday bro", "Happy bday!", "Good night", "Going to sleep now", "I'm really tired after work", "Thank you so much",
            "I love you", "miss you", "On my way", "it's raining again", "I'm so hungry", "so hungry rn", "need coffee", "just finished my workout",
            "Merry Christmas", "good luck with the interview", "I'm not sure what you mean", "can you send me the link", "the meeting is at ten",
            "want to get pizza tonight", "I'm sorry", "that's so funny",
        )
        val wanted = messages.indices.filter { messages[it].text in pick }.toSet()
        val after = replay(fewer = false, screenOf = wanted)
        val before = replay(fewer = true, screenOf = wanted)
        for (i in after.screens.indices) {
            println("EMOJI-SCREEN new\n" + after.screens[i])
            println("EMOJI-SCREEN 0.1.6\n" + before.screens[i])
        }
    }
}
