package io.github.namanwtf.kaon.ui.state

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The one recommended voice download (Settings, Voice typing and the setup screen): what Kaon picks per language, and its size. */
class VoicePlanTest {
    private class Host(override var state: SpeechModelState = SpeechModelState.Missing) : SpeechModelHost {
        override fun download() {}
        override fun cancel() {}
        override fun remove() {}
        override fun dismiss() {}
        override fun refresh() {}
    }

    private fun offer(languages: List<String>, mb: Int, own: Int, state: SpeechModelState = SpeechModelState.Missing, shared: Int = 2) =
        VoicePackOffer("p" + languages.first(), languages, mb, emptyList(), Host(state), own, shared)

    private val model = VoicePlan.MODEL_MEGABYTES

    @Test
    fun withoutPacksTheSpeechModelIsTheOneDownload() {
        val plan = VoicePlan.of(Host(), VoicePacks(emptyList(), listOf("cy")), packsOn = true, detectLanguage = false)
        assertEquals(1, plan.get.size)
        assertTrue(plan.get.single() is VoicePlan.Item.Model)
        assertEquals(model, plan.megabytes)
        assertEquals(listOf("cy"), plan.missingFor)
    }

    @Test
    fun aLanguageWithAPackGetsThePackAloneAndTwoPacksShareTheirFilesOnce() {
        val one = VoicePlan.of(Host(), VoicePacks(listOf(offer(listOf("hi"), 47, 41)), emptyList()), packsOn = true, detectLanguage = false)
        assertEquals(47, one.megabytes)
        assertTrue(one.get.single() is VoicePlan.Item.Pack)
        val two = VoicePlan.of(Host(), VoicePacks(listOf(offer(listOf("hi"), 47, 41), offer(listOf("en"), 41, 35)), emptyList()), packsOn = true, detectLanguage = false)
        assertEquals(41 + 35 + 6, two.megabytes, "the engine and detectors once")
        assertEquals(listOf("hi", "en"), two.missingFor)
    }

    @Test
    fun languagesWithoutAPackAddTheSpeechModelCountingItsDetectorOnce() {
        val some = VoicePlan.of(Host(), VoicePacks(listOf(offer(listOf("hi"), 47, 41)), listOf("cy")), packsOn = true, detectLanguage = false)
        assertEquals(41 + 6 - 2 + model, some.megabytes)
        assertEquals(listOf("hi", "cy"), some.missingFor)
        assertFalse(some.detectNeedsModel)
    }

    /** "Detect the language" with a pack for every language: as in 0.1.39, the speech model is neither recommended nor needed for "ready". */
    @Test
    fun detectingTheLanguageDoesNotAskForTheSpeechModelWhenPacksServeEveryLanguage() {
        val detect = VoicePlan.of(Host(), VoicePacks(listOf(offer(listOf("hi"), 47, 41)), emptyList()), packsOn = true, detectLanguage = true)
        assertTrue(detect.get.none { it is VoicePlan.Item.Model })
        assertEquals(47, detect.megabytes)
        assertEquals(listOf("hi"), detect.missingFor)
        assertTrue(detect.detectNeedsModel, "said once on the setup screen, not asked for")
        val ready = VoicePlan.of(Host(), VoicePacks(listOf(offer(listOf("hi"), 47, 41, SpeechModelState.Ready(45_000_000))), emptyList()), packsOn = true, detectLanguage = true)
        assertTrue(ready.ready, "the packs on the phone are ready, detecting or not")
        // with the speech model on the phone there is nothing to say
        val withModel = VoicePlan.of(Host(SpeechModelState.Ready(58_000_000)), VoicePacks(listOf(offer(listOf("hi"), 47, 41, SpeechModelState.Ready(45_000_000))), emptyList()), packsOn = true, detectLanguage = true)
        assertTrue(withModel.ready)
        assertFalse(withModel.detectNeedsModel)
    }

    @Test
    fun packsOffIsTheSpeechModelForEveryLanguage() {
        val plan = VoicePlan.of(Host(), VoicePacks(listOf(offer(listOf("hi"), 47, 41)), listOf("cy")), packsOn = false, detectLanguage = false)
        assertTrue(plan.get.single() is VoicePlan.Item.Model)
        assertEquals(model, plan.megabytes)
    }

    @Test
    fun whatIsOnThePhoneIsNotAskedForAgain() {
        val ready = VoicePlan.of(Host(SpeechModelState.Ready(58_000_000)), VoicePacks(listOf(offer(listOf("hi"), 47, 41, SpeechModelState.Ready(45_000_000))), emptyList()), packsOn = true, detectLanguage = false)
        assertTrue(ready.ready)
        // the speech model there and no pack: the pack is still recommended, as "more accurate and less battery"
        val better = VoicePlan.of(Host(SpeechModelState.Ready(58_000_000)), VoicePacks(listOf(offer(listOf("hi"), 47, 41)), emptyList()), packsOn = true, detectLanguage = false)
        assertTrue(better.onlyBetter(SpeechModelState.Ready(58_000_000)))
        assertEquals(41 + 6 - 2, better.megabytes, "the speech model already brings the voice detector")
    }
}
