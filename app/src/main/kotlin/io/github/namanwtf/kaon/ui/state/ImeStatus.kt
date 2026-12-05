package io.github.namanwtf.kaon.ui.state

/** Whether Kaon is switched on in the system's keyboard list, and whether it is the keyboard in use right now. */
data class ImeStatus(val enabled: Boolean, val selected: Boolean) {
    val ready: Boolean get() = enabled && selected

    companion object {
        val NONE = ImeStatus(enabled = false, selected = false)

        /**
         * @param enabledIds ids of the enabled input methods, as `package/class` (what `Settings.Secure` and the
         *   input method manager report)
         * @param defaultId id of the current default input method, or null if unknown
         * @param packageName this app's package
         *
         * Selected implies enabled: a keyboard that is the default is on, even if the list was read a moment earlier.
         */
        fun evaluate(enabledIds: Collection<String>, defaultId: String?, packageName: String): ImeStatus {
            val prefix = "$packageName/"
            val selected = defaultId?.startsWith(prefix) == true
            val enabled = selected || enabledIds.any { it.startsWith(prefix) }
            return ImeStatus(enabled, selected)
        }

        /** Parses `Settings.Secure.ENABLED_INPUT_METHODS`: ids separated by `:`, each possibly followed by subtype data. */
        fun parseEnabledList(raw: String?): List<String> =
            raw.orEmpty().split(':').map { it.substringBefore(';').trim() }.filter { it.isNotEmpty() }
    }
}

enum class OnboardingStep { ENABLE, SWITCH, TRY, CUSTOMISE }

/**
 * The guided first-run flow as a state machine. The screen feeds it the live [ImeStatus] (read on resume and when the
 * window regains focus, never by polling) and the user's Next / Back presses.
 *
 * Rules: the user cannot get past "enable" before Kaon is enabled, nor past "switch" before it is the selected keyboard;
 * when the status completes the step the user is on, the flow moves on by itself; if the status goes backwards (the user
 * turned Kaon off again) the flow steps back to the first unfinished step.
 */
data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.ENABLE,
    val status: ImeStatus = ImeStatus.NONE,
) {
    /** The furthest step the current [status] allows. */
    val furthest: OnboardingStep get() = furthestFor(status)

    val isLast: Boolean get() = step == OnboardingStep.CUSTOMISE
    val index: Int get() = step.ordinal
    val stepCount: Int get() = OnboardingStep.entries.size

    /** True when the current step is done and Next may be used. */
    val canAdvance: Boolean get() = !isLast && step.ordinal < furthest.ordinal

    fun onStatus(new: ImeStatus): OnboardingState {
        val limit = furthestFor(new)
        var target = step
        if (target == OnboardingStep.ENABLE && new.enabled) target = OnboardingStep.SWITCH
        if (target == OnboardingStep.SWITCH && new.selected) target = OnboardingStep.TRY
        if (target.ordinal > limit.ordinal) target = limit
        return OnboardingState(target, new)
    }

    fun next(): OnboardingState =
        if (canAdvance) copy(step = OnboardingStep.entries[step.ordinal + 1]) else this

    fun back(): OnboardingState {
        val p = OnboardingStep.entries.getOrNull(step.ordinal - 1) ?: return this
        return copy(step = p)
    }

    private fun furthestFor(s: ImeStatus): OnboardingStep = when {
        !s.enabled -> OnboardingStep.ENABLE
        !s.selected -> OnboardingStep.SWITCH
        else -> OnboardingStep.CUSTOMISE
    }
}
