package io.github.namanwtf.kaon.keyboard

enum class ShiftState {
    OFF,

    /** Next letter is a capital, then back to [OFF]. */
    ONCE,

    /** Caps lock. */
    LOCKED,
}

/**
 * Shift key behaviour, independent of Android so it can be tested.
 *
 *  - tap: off -> once -> off; two taps within [doubleTapMs] lock caps; a tap while locked unlocks
 *  - hold shift and type: the keys typed meanwhile are capitals and shift returns to its previous state on release
 *  - after a character is typed, "once" falls back to "off"
 *  - automatic capitalisation can raise shift to "once" ([setAuto]) and lower it again if the cursor moves
 *    somewhere that does not need a capital, but never overrides what the user chose
 */
class ShiftStateMachine(private val doubleTapMs: Long = 350L) {
    var state: ShiftState = ShiftState.OFF
        private set

    /** True if the current [ShiftState.ONCE] was set automatically (not by the user). */
    var isAuto: Boolean = false
        private set

    val isUpperCase: Boolean get() = state != ShiftState.OFF

    private var held = false
    private var chorded = false
    private var stateBeforeHold = ShiftState.OFF
    private var autoBeforeHold = false
    private var lastTapAt = Long.MIN_VALUE / 2

    /** The shift key went down. */
    fun onShiftDown() {
        held = true
        chorded = false
        stateBeforeHold = state
        autoBeforeHold = isAuto
        if (state == ShiftState.OFF) {
            state = ShiftState.ONCE
            isAuto = false
        }
    }

    /** Any other key went down while shift is held: shift becomes a modifier instead of a tap. */
    fun onOtherKeyDown() {
        if (held) chorded = true
    }

    /** The shift key went up. [nowMs] is the event time. Returns true if the state changed. */
    fun onShiftUp(nowMs: Long): Boolean {
        val before = state
        held = false
        if (chorded) {
            // used as a modifier: put things back (a held shift never changes a caps lock)
            state = if (stateBeforeHold == ShiftState.LOCKED) ShiftState.LOCKED else ShiftState.OFF
            isAuto = false
            return state != before
        }
        when (stateBeforeHold) {
            ShiftState.OFF -> {
                state = ShiftState.ONCE
                lastTapAt = nowMs
            }
            ShiftState.ONCE -> {
                state = if (!autoBeforeHold && nowMs - lastTapAt <= doubleTapMs) ShiftState.LOCKED else ShiftState.OFF
                lastTapAt = nowMs
            }
            ShiftState.LOCKED -> state = ShiftState.OFF
        }
        isAuto = false
        return state != before
    }

    /** The shift touch was cancelled (not released): go back to what it was before it went down. */
    fun cancelHold() {
        if (!held) return
        held = false
        chorded = false
        state = stateBeforeHold
        isAuto = autoBeforeHold
    }

    /** A character was typed. Returns true if the state changed. */
    fun onCharacterTyped(): Boolean {
        if (held) return false
        if (state == ShiftState.ONCE) {
            state = ShiftState.OFF
            isAuto = false
            return true
        }
        return false
    }

    /** Automatic capitalisation says a capital is wanted (true) or not (false). Returns true if the state changed. */
    fun setAuto(wanted: Boolean): Boolean {
        if (held) return false
        return if (wanted) {
            if (state == ShiftState.OFF) {
                state = ShiftState.ONCE
                isAuto = true
                true
            } else false
        } else if (state == ShiftState.ONCE && isAuto) {
            state = ShiftState.OFF
            isAuto = false
            true
        } else false
    }

    /** Forces caps lock on or off (all-caps fields). */
    fun setLocked(locked: Boolean) {
        state = if (locked) ShiftState.LOCKED else ShiftState.OFF
        isAuto = false
    }

    /** Puts back a state the user had chosen before the keyboard view was rebuilt (rotation, fold). */
    fun restore(saved: ShiftState) {
        if (held) return
        state = saved
        isAuto = false
    }

    fun reset() {
        state = ShiftState.OFF
        isAuto = false
        held = false
        chorded = false
        lastTapAt = Long.MIN_VALUE / 2
    }
}
