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
 * Replays chat messages letter by letter through the real [InputLogic] and the emoji suggestions, the way the keyboard runs
 * them, each message in a field of its own, and measures how often an emoji is offered, how often the offer fits the message,
 * and how many offers do not (the user taps none of them: the most offers there can be). Kaon 0.1.6's rules ("Fewer emoji
 * suggestions") and the new ones are measured on the same messages. Two sets, both written for Kaon:
 * src/test/resources/emoji/chat_replay_en.txt, the messages the rules and the data were tuned on, and chat_heldout_en.txt,
 * written afterwards and never tuned on, which is the honest measure.
 */
class EmojiReplayTest {
    private val list: EmojiList = EmojiTestSupport.realList()
    private val index: EmojiWordIndex = EmojiTestSupport.realIndex(list)
    private val chat: EmojiWordIndex = EmojiTestSupport.file("chat_en.txt").inputStream().use {
        EmojiWordIndex.parse(InputStreamReader(it, Charsets.UTF_8), list.setHash, list.entries.size)
    } ?: error("chat_en.txt does not fit emoji.txt")

    class Message(val text: String, val fits: Set<String>)

    private fun read(name: String): List<Message> = File("src/test/resources/emoji/$name").readLines()
        .filter { it.isNotBlank() && !it.startsWith("# ") }
        .map { line ->
            val tab = line.indexOf('\t')
            if (tab < 0) Message(line.trim(), emptySet())
            else Message(line.substring(0, tab).trim(), line.substring(tab + 1).split(' ').filter { it.isNotBlank() }.map(::plain).toSet())
        }

    /** The messages the rules were tuned on. */
    private val messages: List<Message> = read("chat_replay_en.txt")

    /** Messages written after the tuning and never used for it. */
    private val heldOut: List<Message> = read("chat_heldout_en.txt")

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

    /** Prints every offer and every miss (run with -Dkaon.emojiReplayDebug). */
    private val debug = System.getProperty("kaon.emojiReplayDebug") != null

    /**
     * Types every message of [messages] letter by letter; with [freshFields] (the default) each in a field of its own, else all
     * in one field, as a chat app may keep its field after sending.
     */
    fun replay(fewer: Boolean, screenOf: Set<Int> = emptySet(), freshFields: Boolean = true, messages: List<Message> = this.messages): Result {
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
    fun onTheHeldOutMessagesTheNewRulesBeat016() {
        val before = replay(fewer = true, messages = heldOut)
        val after = replay(fewer = false, messages = heldOut)
        println("EMOJI-HELDOUT 0.1.6 (Fewer emoji suggestions on): $before")
        println("EMOJI-HELDOUT new rules (default):                $after")
        assertTrue(heldOut.size >= 150, "at least 150 held-out messages: ${heldOut.size}")
        // the guards, from what was measured when the set was first run (0.1.6: hit 61 %, 65 % of offers fit, 6.3 false offers
        // per 100 words, 6.0 offers per 100 words of everyday messages; new: 78 %, 79 %, 4.6 and 4.6), less some slack
        assertTrue(after.hitRate >= before.hitRate + 12, "more messages get a fitting emoji: $before / $after")
        assertTrue(after.falsePer100 <= before.falsePer100 - 1.0, "fewer offers that do not fit: $before / $after")
        assertTrue(after.fitShare >= before.fitShare + 8, "a larger share of the offers fits: $before / $after")
        assertTrue(after.plainOffers * 100.0 / after.plainWords <= before.plainOffers * 100.0 / before.plainWords,
            "in everyday messages no more often than 0.1.6: $before / $after")
        printKinds("EMOJI-HELDOUT-KIND", heldOut, before, after)
    }

    /** The owner's kinds of message: those whose fitting emoji include the kind's emoji, and how many of them got one. */
    private fun printKinds(tag: String, messages: List<Message>, before: Result, after: Result) {
        for ((kind, emoji) in OWNER_KINDS) {
            val of = messages.indices.filter { plain(emoji) in messages[it].fits }
            if (of.isEmpty()) continue
            println("$tag %-22s %3d messages: 0.1.6 %3d%%, new %3d%%".format(kind, of.size, of.count { it in before.hitMessages } * 100 / of.size, of.count { it in after.hitMessages } * 100 / of.size))
        }
    }

    @Test
    fun theNewRulesOfferMoreFittingEmojiAndStayCalm() {
        val before = replay(fewer = true)
        val after = replay(fewer = false)
        println("EMOJI-REPLAY 0.1.6 (Fewer emoji suggestions on): $before")
        println("EMOJI-REPLAY new rules (default):                $after")
        assertTrue(messages.size >= 300, "a few hundred messages: ${messages.size}")
        // (tuned on these: measured 0.1.6 hit 64 %, 4.1 false offers per 100 words; new 75 %, 2.4)
        assertTrue(after.hitRate >= before.hitRate + 8, "the new rules find a fitting emoji for more messages: $before / $after")
        assertTrue(after.falsePer100 <= before.falsePer100 - 1.0, "fewer offers that do not fit than before: $before / $after")
        // calm: in everyday chat that calls for no emoji, an offer every few messages at most, and not more often than in 0.1.6
        val plainPer100 = after.plainOffers * 100.0 / after.plainWords
        assertTrue(plainPer100 <= before.plainOffers * 100.0 / before.plainWords, "more offers in plain chat than 0.1.6: $before / $after")
        assertTrue(after.plainMessages >= 4 * after.plainOffers, "an offer every few plain messages at most: $after")
        // (and in one field for all messages, as a chat app may keep it: printed for comparison)
        println("EMOJI-REPLAY one field, 0.1.6: ${replay(fewer = true, freshFields = false)}")
        println("EMOJI-REPLAY one field, new:   ${replay(fewer = false, freshFields = false)}")
        printKinds("EMOJI-KIND", messages, before, after)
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
        val screens = replay(fewer = false, screenOf = messages.indices.toSet()).screens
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
        // and some of the held-out messages, as they came out (picked before they were run)
        val held = listOf(
            "yo happy birthday man, have a good one", "heading to bed now, talk tomorrow", "thanks so much for coming", "congrats on the new job",
            "be there soon", "feel better soon", "it's pouring outside", "the rain won't stop", "need my coffee first", "back from the gym",
            "ice cream time", "can you call me when you get a chance", "my phone is about to die", "I'll be working from home tomorrow",
        )
        val wantedHeld = heldOut.indices.filter { heldOut[it].text in held }.toSet()
        val afterHeld = replay(fewer = false, screenOf = wantedHeld, messages = heldOut)
        val beforeHeld = replay(fewer = true, screenOf = wantedHeld, messages = heldOut)
        for (i in afterHeld.screens.indices) {
            println("EMOJI-SCREEN held-out new\n" + afterHeld.screens[i])
            println("EMOJI-SCREEN held-out 0.1.6\n" + beforeHeld.screens[i])
        }
    }
}
