package io.github.namanwtf.kaon.ime

import io.github.namanwtf.kaon.dictation.DictationEngine
import io.github.namanwtf.kaon.voiceclient.DictationOptions
import io.github.namanwtf.kaon.ime.swipe.NeuralGuard
import io.github.namanwtf.kaon.voiceclient.VoiceClient

/*
 * The parts of the keyboard that stand in for others before the first unlock after a restart, when the app's
 * credential-encrypted storage cannot be read (see KaonInputMethodService and docs/PRIVACY.md, "Before the first unlock").
 */

/**
 * No voice typing before the first unlock: the built-in speech model is in credential-encrypted storage, its setup screen and
 * the Kaon Voice add-on's cannot open before the unlock. The mic is not shown then ([io.github.namanwtf.kaon.directboot.BeforeUnlock.FORCED]);
 * this answers a tap that comes anyway with "not there". Nothing is bound, nothing is opened.
 */
internal object NoVoiceBeforeUnlock : DictationEngine {
    override fun availability(): VoiceClient.Availability = VoiceClient.Availability.NOT_INSTALLED
    override fun start(options: DictationOptions, callback: VoiceClient.Callback): Boolean = false
    override fun stop() {}
    override fun release() {}
}

/**
 * No neural swipe model before the first unlock. The guard that switches the model off after a crash keeps its record in
 * credential-encrypted storage, so it could not protect the lock screen from a crash loop; swipe typing is off before the
 * unlock anyway ([io.github.namanwtf.kaon.directboot.BeforeUnlock.FORCED]).
 */
internal object NoNeuralBeforeUnlock : NeuralGuard {
    override fun mayUseNeural(): Boolean = false
    override val proven: Boolean = false
    override fun beginFirstUse() {}
    override fun endFirstUse(ran: Boolean) {}
}
