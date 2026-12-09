package io.github.namanwtf.kaon.gesture

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every overlapping-finger case of [MultiPointerRobustnessTest] again, with the gesture switches a new user has (selecting with
 * the trackpad included): fast two-thumb typing must type the same letters as in 0.1.13.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiPointerShippedDefaultsTest : MultiPointerRobustnessTest() {
    override val config: GestureConfig = GestureRig.SHIPPED
}
