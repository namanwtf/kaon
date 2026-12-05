package io.github.namanwtf.kaon.ui

import io.github.namanwtf.kaon.ui.state.ImeStatus
import io.github.namanwtf.kaon.ui.state.NavState
import io.github.namanwtf.kaon.ui.state.OnboardingState
import io.github.namanwtf.kaon.ui.state.OnboardingStep
import io.github.namanwtf.kaon.ui.state.Route
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NavStateTest {
    @Test
    fun firstRunStartsInOnboardingAndLaterRunsOnHome() {
        assertEquals(Route.ONBOARDING, NavState.initial(onboardingDone = false).top)
        assertEquals(Route.HOME, NavState.initial(onboardingDone = true).top)
    }

    @Test
    fun pushAndPop() {
        val home = NavState.initial(true)
        val typing = home.push(Route.TYPING)
        assertEquals(listOf(Route.HOME, Route.TYPING), typing.stack)
        assertTrue(typing.canPop)
        assertEquals(home, typing.pop())
        assertFalse(home.canPop)
        assertSame(home, home.pop())
    }

    @Test
    fun pushingTheCurrentScreenAgainDoesNothing() {
        val s = NavState.initial(true).push(Route.ABOUT)
        assertSame(s, s.push(Route.ABOUT))
    }

    @Test
    fun finishingTheRootOnboardingReplacesItWithHome() {
        val s = NavState.initial(false).finishOnboarding()
        assertEquals(listOf(Route.HOME), s.stack)
    }

    @Test
    fun finishingAnOnboardingOpenedFromHomeGoesBack() {
        val s = NavState.initial(true).push(Route.ONBOARDING).finishOnboarding()
        assertEquals(listOf(Route.HOME), s.stack)
    }

    @Test
    fun backFromAnOnboardingOpenedFromHomeReturnsToHome() {
        val s = NavState.initial(true).push(Route.ONBOARDING)
        assertTrue(s.canPop, "so the back handler stays enabled on the first step")
        assertEquals(Route.HOME, s.pop().top)
        assertFalse(NavState.initial(false).canPop, "the first-run root has nothing to go back to: back leaves the app")
    }

    @Test
    fun savedIdsRoundTripAndUnknownIdsAreDropped() {
        val s = NavState.initial(true).push(Route.ABOUT).push(Route.LICENCES)
        assertEquals(s, NavState.fromIds(s.toIds()))
        assertEquals(listOf(Route.HOME, Route.PRIVACY), NavState.fromIds(listOf("home", "gone", "privacy")).stack)
        assertEquals(listOf(Route.HOME), NavState.fromIds(listOf("nope")).stack)
        assertEquals(listOf(Route.HOME), NavState.fromIds(emptyList()).stack)
    }

    @Test
    fun routeIdsAreUnique() {
        assertEquals(Route.entries.size, Route.entries.map { it.id }.toSet().size)
    }
}

class ImeStatusTest {
    private val pkg = "io.github.namanwtf.kaon"

    @Test
    fun enabledAndSelectedAreReadFromTheIds() {
        val enabled = listOf("com.other/.Ime", "$pkg/.ime.KaonInputMethodService")
        assertEquals(ImeStatus(enabled = true, selected = false), ImeStatus.evaluate(enabled, "com.other/.Ime", pkg))
        assertEquals(ImeStatus(enabled = true, selected = true), ImeStatus.evaluate(enabled, "$pkg/.ime.KaonInputMethodService", pkg))
        assertEquals(ImeStatus.NONE, ImeStatus.evaluate(listOf("com.other/.Ime"), null, pkg))
    }

    @Test
    fun selectedImpliesEnabled() {
        val s = ImeStatus.evaluate(emptyList(), "$pkg/.Service", pkg)
        assertTrue(s.enabled && s.selected && s.ready)
    }

    @Test
    fun aPackageWithTheSamePrefixIsNotKaon() {
        assertEquals(ImeStatus.NONE, ImeStatus.evaluate(listOf("$pkg.debug/.Service"), "$pkg.debug/.Service", pkg))
        // the debug build has its own package and is matched by its own name
        assertTrue(ImeStatus.evaluate(listOf("$pkg.debug/.Service"), null, "$pkg.debug").enabled)
    }

    @Test
    fun enabledListParsingIgnoresSubtypeData() {
        val raw = "com.a/.Ime;123;456:io.github.namanwtf.kaon/.ime.KaonInputMethodService;789:com.b/.Other"
        assertEquals(
            listOf("com.a/.Ime", "io.github.namanwtf.kaon/.ime.KaonInputMethodService", "com.b/.Other"),
            ImeStatus.parseEnabledList(raw),
        )
        assertEquals(emptyList(), ImeStatus.parseEnabledList(null))
        assertEquals(emptyList(), ImeStatus.parseEnabledList(""))
    }
}

class OnboardingStateTest {
    private val off = ImeStatus.NONE
    private val on = ImeStatus(enabled = true, selected = false)
    private val ready = ImeStatus(enabled = true, selected = true)

    @Test
    fun startsAtEnableAndCannotAdvanceUntilEnabled() {
        val s = OnboardingState()
        assertEquals(OnboardingStep.ENABLE, s.step)
        assertFalse(s.canAdvance)
        assertSame(s, s.next())
    }

    @Test
    fun enablingMovesOnToSwitchByItself() {
        val s = OnboardingState().onStatus(on)
        assertEquals(OnboardingStep.SWITCH, s.step)
        assertFalse(s.canAdvance) // not selected yet
    }

    @Test
    fun selectingMovesOnToTry() {
        val s = OnboardingState().onStatus(on).onStatus(ready)
        assertEquals(OnboardingStep.TRY, s.step)
        assertTrue(s.canAdvance)
    }

    @Test
    fun enabledAndSelectedInOneGoSkipsTwoSteps() {
        assertEquals(OnboardingStep.TRY, OnboardingState().onStatus(ready).step)
    }

    @Test
    fun nextAndBackWalkTheSteps() {
        var s = OnboardingState().onStatus(ready)
        s = s.next()
        assertEquals(OnboardingStep.CUSTOMISE, s.step)
        assertTrue(s.isLast)
        assertFalse(s.canAdvance)
        assertSame(s, s.next())
        s = s.back().back()
        assertEquals(OnboardingStep.SWITCH, s.step)
    }

    @Test
    fun backOnTheFirstStepStaysPut() {
        val s = OnboardingState()
        assertSame(s, s.back())
    }

    @Test
    fun turningKaonOffAgainStepsBack() {
        val atCustomise = OnboardingState().onStatus(ready).next()
        assertEquals(OnboardingStep.ENABLE, atCustomise.onStatus(off).step)
        assertEquals(OnboardingStep.SWITCH, atCustomise.onStatus(on).step)
    }

    @Test
    fun aRefreshMovesOnFromACompletedStep() {
        val s = OnboardingState().onStatus(ready).back() // user went back to "switch" to look at it
        assertEquals(OnboardingStep.SWITCH, s.step)
        // a refresh with the same status moves on again, because "switch" is complete
        assertEquals(OnboardingStep.TRY, s.onStatus(ready).step)
    }
}
