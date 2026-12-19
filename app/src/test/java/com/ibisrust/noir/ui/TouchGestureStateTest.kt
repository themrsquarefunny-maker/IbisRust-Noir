package com.ibisrust.noir.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exercises the multitouch gesture combinations that used to leave stray dots:
 * every sequence below must either commit a clean single-finger stroke or
 * discard in-progress work when a second finger joins — never commit mid-navigation.
 */
class TouchGestureStateTest {
    private fun List<TouchInstruction>.hasCommit(): Boolean =
        any { it is TouchInstruction.CommitStroke }

    private fun List<TouchInstruction>.hasCancelStroke(): Boolean =
        any { it is TouchInstruction.CancelStroke }

    @Test
    fun `clean brush tap begins and commits a stroke`() {
        val state = TouchGestureState()
        val down = state.down(TouchMode.DRAW, insideCanvas = true)
        assertEquals(listOf<TouchInstruction>(TouchInstruction.BeginStroke), down)
        assertEquals(TouchGesture.DRAW, state.gesture)

        val up = state.up()
        assertEquals(listOf<TouchInstruction>(TouchInstruction.CommitStroke), up)
        assertEquals(TouchGesture.NONE, state.gesture)
    }

    @Test
    fun `second finger during a stroke cancels it and never commits`() {
        val state = TouchGestureState()
        val all = ArrayList<TouchInstruction>()
        all += state.down(TouchMode.DRAW, insideCanvas = true)
        all += state.pointerDown(2)
        all += state.pointerUp(2)
        all += state.up()

        assertTrue(all.hasCancelStroke())
        assertFalse(
            "multitouch navigation must never commit a stroke",
            all.hasCommit()
        )
        assertEquals(TouchGesture.NONE, state.gesture)
        assertEquals(TouchPending.NONE, state.pending)
    }

    @Test
    fun `second finger switches an active stroke into transform navigation`() {
        val state = TouchGestureState()
        state.down(TouchMode.DRAW, insideCanvas = true)
        val instructions = state.pointerDown(2)

        assertTrue(instructions.hasCancelStroke())
        assertTrue(instructions.any { it is TouchInstruction.BeginTransform })
        assertEquals(TouchGesture.TRANSFORM, state.gesture)
    }

    @Test
    fun `fill tap arms a pending action and executes on clean release`() {
        val state = TouchGestureState()
        val down = state.down(TouchMode.FILL, insideCanvas = true)
        assertEquals(listOf<TouchInstruction>(TouchInstruction.ArmPending(TouchPending.FILL)), down)
        assertEquals(TouchPending.FILL, state.pending)
        assertEquals(TouchGesture.NONE, state.gesture)

        val up = state.up()
        assertEquals(listOf<TouchInstruction>(TouchInstruction.ExecutePending(TouchPending.FILL)), up)
        assertEquals(TouchPending.NONE, state.pending)
    }

    @Test
    fun `fill interrupted by a second finger never executes`() {
        val state = TouchGestureState()
        val all = ArrayList<TouchInstruction>()
        all += state.down(TouchMode.FILL, insideCanvas = true)
        all += state.pointerDown(2)
        all += state.pointerUp(2)
        all += state.up()

        assertTrue(all.any { it is TouchInstruction.CancelPending })
        assertFalse(
            "an interrupted fill must not flood the layer",
            all.any { it is TouchInstruction.ExecutePending }
        )
        assertEquals(TouchPending.NONE, state.pending)
    }

    @Test
    fun `picker tap samples only on clean release`() {
        val state = TouchGestureState()
        state.down(TouchMode.PICK, insideCanvas = true)
        val up = state.up()
        assertEquals(listOf<TouchInstruction>(TouchInstruction.ExecutePending(TouchPending.PICK)), up)

        val interrupted = TouchGestureState()
        interrupted.down(TouchMode.PICK, insideCanvas = true)
        interrupted.pointerDown(2)
        val afterUp = interrupted.up()
        assertTrue(afterUp.none { it is TouchInstruction.ExecutePending })
    }

    @Test
    fun `pan tool translates the canvas without any stroke`() {
        val state = TouchGestureState()
        val down = state.down(TouchMode.PAN, insideCanvas = true)
        assertEquals(listOf<TouchInstruction>(TouchInstruction.StartPan), down)
        assertEquals(TouchGesture.PAN, state.gesture)

        val up = state.up()
        assertTrue(up.isEmpty())
        assertFalse(up.hasCommit())
    }

    @Test
    fun `touch outside the document pans instead of drawing`() {
        val state = TouchGestureState()
        val down = state.down(TouchMode.DRAW, insideCanvas = false)
        assertEquals(listOf<TouchInstruction>(TouchInstruction.StartPan), down)
        assertEquals(TouchGesture.PAN, state.gesture)
    }

    @Test
    fun `lifting one of two fingers continues with single-finger panning`() {
        val state = TouchGestureState()
        state.down(TouchMode.DRAW, insideCanvas = true)
        state.pointerDown(2)
        val pointerUp = state.pointerUp(2)

        assertEquals(listOf<TouchInstruction>(TouchInstruction.SwitchToPan), pointerUp)
        assertEquals(TouchGesture.PAN, state.gesture)
        assertTrue(state.up().isEmpty())
    }

    @Test
    fun `three fingers keep the transform alive until one remains`() {
        val state = TouchGestureState()
        state.down(TouchMode.DRAW, insideCanvas = true)
        state.pointerDown(3)
        assertEquals(TouchGesture.TRANSFORM, state.gesture)

        val stillThree = state.pointerUp(3)
        assertTrue(stillThree.isEmpty())
        assertEquals(TouchGesture.TRANSFORM, state.gesture)

        val downToOne = state.pointerUp(2)
        assertEquals(listOf<TouchInstruction>(TouchInstruction.SwitchToPan), downToOne)
        assertEquals(TouchGesture.PAN, state.gesture)
    }

    @Test
    fun `system cancel discards the in-progress stroke`() {
        val state = TouchGestureState()
        state.down(TouchMode.DRAW, insideCanvas = true)
        val cancel = state.cancel()

        assertTrue(cancel.hasCancelStroke())
        assertFalse(cancel.hasCommit())
        assertEquals(TouchGesture.NONE, state.gesture)
        assertTrue(state.up().isEmpty())
    }

    @Test
    fun `system cancel clears a pending fill`() {
        val state = TouchGestureState()
        state.down(TouchMode.FILL, insideCanvas = true)
        val cancel = state.cancel()

        assertTrue(cancel.any { it is TouchInstruction.CancelPending })
        assertEquals(TouchPending.NONE, state.pending)
        assertTrue(state.up().isEmpty())
    }

    @Test
    fun `failed stroke start returns to idle without committing later`() {
        val state = TouchGestureState()
        state.down(TouchMode.DRAW, insideCanvas = true)
        state.reset()

        assertEquals(TouchGesture.NONE, state.gesture)
        assertTrue(state.up().isEmpty())
    }

    @Test
    fun `a stale stroke is defensively cancelled by the next touchdown`() {
        val state = TouchGestureState()
        state.down(TouchMode.DRAW, insideCanvas = true)
        val secondDown = state.down(TouchMode.DRAW, insideCanvas = true)

        assertTrue(secondDown.hasCancelStroke())
        assertTrue(secondDown.any { it is TouchInstruction.BeginStroke })
        assertEquals(TouchGesture.DRAW, state.gesture)
    }

    @Test
    fun `pan-to-zoom sequence leaves no stroke or pending state`() {
        val state = TouchGestureState()
        val all = ArrayList<TouchInstruction>()
        // Finger one lands with the brush tool, finger two joins, fingers move, both lift.
        all += state.down(TouchMode.DRAW, insideCanvas = true)
        all += state.pointerDown(2)
        all += state.pointerUp(2)
        all += state.up()

        assertFalse(all.hasCommit())
        assertTrue(all.none { it is TouchInstruction.ExecutePending })
        assertEquals(TouchGesture.NONE, state.gesture)
        assertEquals(TouchPending.NONE, state.pending)
    }

    @Test
    fun `shape tools follow the same stroke path as brushes`() {
        // The view maps Line/Rectangle/Oval to TouchMode.DRAW; identical decisions apply.
        val state = TouchGestureState()
        state.down(TouchMode.DRAW, insideCanvas = true)
        assertEquals(TouchGesture.DRAW, state.gesture)
        state.pointerDown(2)
        assertEquals(TouchGesture.TRANSFORM, state.gesture)
        state.pointerUp(2)
        assertEquals(TouchGesture.PAN, state.gesture)
        assertTrue(state.up().isEmpty())
    }
}
