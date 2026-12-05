package com.tvplayer.poc.ui

/**
 * OK on the remote: a short press clicks, holding it ([LONG_PRESS_MS]) opens the context menu - exactly one of the
 * two, never both. Fed with the raw key events (Android repeats KeyDown while a key is held). Pure, unit-tested.
 */
class LongPress(private val longPressMs: Long = LONG_PRESS_MS) {
    enum class Action { NONE, CLICK, LONG_CLICK }

    private var downAt = -1L
    private var fired = false

    /** A KeyDown of OK; [repeatCount] 0 = the first one, > 0 = auto-repeat while held. */
    fun down(repeatCount: Int, timeMs: Long): Action {
        if (repeatCount == 0 || downAt < 0) { downAt = timeMs; fired = false; return Action.NONE }
        if (!fired && timeMs - downAt >= longPressMs) { fired = true; return Action.LONG_CLICK }
        return Action.NONE
    }

    /** The KeyUp of OK. A KeyUp without its KeyDown (it went to another window) does nothing. */
    fun up(): Action {
        val action = when {
            downAt < 0 -> Action.NONE
            fired -> Action.NONE
            else -> Action.CLICK
        }
        downAt = -1L
        fired = false
        return action
    }

    /** Focus left the element mid-press: forget it. */
    fun cancel() { downAt = -1L; fired = false }

    companion object { const val LONG_PRESS_MS = 600L }
}

/**
 * Swallows OK / Enter until a fresh press starts inside a newly opened dialog: the press that opened it (still held,
 * auto-repeating) must not click the dialog's first button. Pure, unit-tested.
 */
class FreshPressGate {
    private var armed = false

    /** True when the event may pass. [down] false = KeyUp. */
    fun allow(down: Boolean, repeatCount: Int): Boolean {
        if (armed) return true
        if (down && repeatCount == 0) { armed = true; return true }
        return false // a repeat or the release of the old press
    }
}
