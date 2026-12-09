package io.github.namanwtf.kaon.ui.state

import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers

/**
 * Where a settings screen reads what it shows when it opens (files, the learned data): off the main thread, on
 * [Dispatchers.IO]. Tests provide an empty context, so that the reads run in place and a screen is complete once it is idle.
 */
val LocalLoadContext = staticCompositionLocalOf<CoroutineContext> { Dispatchers.IO }
