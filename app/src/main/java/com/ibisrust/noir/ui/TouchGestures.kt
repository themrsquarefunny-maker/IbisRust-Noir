package com.ibisrust.noir.ui

/** What a single-finger touchdown means for the active tool. */
enum class TouchMode { DRAW, FILL, PICK, PAN }

/** Phase of the current touch sequence. */
enum class TouchGesture { NONE, DRAW, PAN, TRANSFORM }

/** One-shot action armed on touchdown and executed only on a clean single-finger release. */
enum class TouchPending { NONE, FILL, PICK }

/** Side effects the view must perform for a gesture transition. */
sealed class TouchInstruction {
    /** Begin one-finger canvas translation. */
    object StartPan : TouchInstruction()

    /** Start an in-progress stroke preview (may be cancelled later). */
    object BeginStroke : TouchInstruction()

    /** Commit the in-progress stroke to document history. */
    object CommitStroke : TouchInstruction()

    /** Discard the in-progress stroke preview without committing. */
    object CancelStroke : TouchInstruction()

    /** Discard a pending fill/pick so it never executes. */
    object CancelPending : TouchInstruction()

    /** Enter two-finger pan/zoom/rotate navigation. */
    object BeginTransform : TouchInstruction()

    /** Two fingers lifted down to one: keep navigating with the remaining finger. */
    object SwitchToPan : TouchInstruction()

    /** Arm a deferred fill/pick for execution on a clean release. */
    data class ArmPending(val kind: TouchPending) : TouchInstruction()

    /** Execute the deferred fill/pick at the touchdown coordinates. */
    data class ExecutePending(val kind: TouchPending) : TouchInstruction()
}

/**
 * Android-free decision core for canvas touch handling.
 *
 * The rules, in order of importance:
 *  1. One finger draws (or pans when the Pan tool is active or the touch starts
 *     outside the document).
 *  2. Two fingers always navigate. The moment a second pointer lands, any
 *     in-progress stroke preview is **discarded**, never committed, and any
 *     pending fill/pick is dropped — so multitouch navigation can never leave
 *     stray dots, strokes, or floods behind.
 *  3. Fill and picker act on a clean single-finger release instead of on touch
 *     down, so a finger that is immediately joined by a second finger performs
 *     nothing.
 *  4. Pointer transitions stay navigable: three or more pointers keep the
 *     transform alive; dropping to one finger continues with panning.
 *
 * Keeping this logic free of Android types lets every transition above be
 * exercised by host unit tests.
 */
class TouchGestureState {
    var gesture: TouchGesture = TouchGesture.NONE
        private set
    var pending: TouchPending = TouchPending.NONE
        private set

    /** Handles a new single finger touching the surface. */
    fun down(mode: TouchMode, insideCanvas: Boolean): List<TouchInstruction> {
        val instructions = ArrayList<TouchInstruction>(3)
        // Defensive: a previous sequence should have ended cleanly; drop stale work.
        if (gesture == TouchGesture.DRAW) instructions += TouchInstruction.CancelStroke
        if (pending != TouchPending.NONE) instructions += TouchInstruction.CancelPending
        gesture = TouchGesture.NONE
        pending = TouchPending.NONE
        when {
            !insideCanvas || mode == TouchMode.PAN -> {
                gesture = TouchGesture.PAN
                instructions += TouchInstruction.StartPan
            }
            mode == TouchMode.FILL -> {
                pending = TouchPending.FILL
                instructions += TouchInstruction.ArmPending(TouchPending.FILL)
            }
            mode == TouchMode.PICK -> {
                pending = TouchPending.PICK
                instructions += TouchInstruction.ArmPending(TouchPending.PICK)
            }
            else -> {
                gesture = TouchGesture.DRAW
                instructions += TouchInstruction.BeginStroke
            }
        }
        return instructions
    }

    /** A stroke preview failed to start; return to idle without committing. */
    fun reset() {
        gesture = TouchGesture.NONE
        pending = TouchPending.NONE
    }

    /** An additional finger landed: navigation wins over any drawing state. */
    fun pointerDown(pointerCount: Int): List<TouchInstruction> {
        if (pointerCount < 2) return emptyList()
        val instructions = ArrayList<TouchInstruction>(3)
        if (gesture == TouchGesture.DRAW) instructions += TouchInstruction.CancelStroke
        if (pending != TouchPending.NONE) {
            instructions += TouchInstruction.CancelPending
            pending = TouchPending.NONE
        }
        gesture = TouchGesture.TRANSFORM
        instructions += TouchInstruction.BeginTransform
        return instructions
    }

    /** A finger lifted while others remain. */
    fun pointerUp(pointerCount: Int): List<TouchInstruction> {
        return when {
            pointerCount == 2 -> {
                gesture = TouchGesture.PAN
                listOf(TouchInstruction.SwitchToPan)
            }
            // Three or more fingers remain: the transform continues untouched.
            else -> emptyList()
        }
    }

    /** The last finger lifted: execute clean pending actions, commit clean strokes. */
    fun up(): List<TouchInstruction> {
        val instructions = ArrayList<TouchInstruction>(2)
        if (pending != TouchPending.NONE) {
            instructions += TouchInstruction.ExecutePending(pending)
            pending = TouchPending.NONE
        }
        if (gesture == TouchGesture.DRAW) instructions += TouchInstruction.CommitStroke
        gesture = TouchGesture.NONE
        return instructions
    }

    /** The system cancelled the gesture: discard in-progress work, execute nothing. */
    fun cancel(): List<TouchInstruction> {
        val instructions = ArrayList<TouchInstruction>(2)
        if (gesture == TouchGesture.DRAW) instructions += TouchInstruction.CancelStroke
        if (pending != TouchPending.NONE) {
            instructions += TouchInstruction.CancelPending
            pending = TouchPending.NONE
        }
        gesture = TouchGesture.NONE
        return instructions
    }
}
