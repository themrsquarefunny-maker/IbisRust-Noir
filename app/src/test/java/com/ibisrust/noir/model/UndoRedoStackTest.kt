package com.ibisrust.noir.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UndoRedoStackTest {
    @Test
    fun `undo redo and branch discard`() {
        val discarded = mutableListOf<String>()
        val stack = UndoRedoStack<String> { discarded += it.label }
        stack.push(UndoRedoStack.Entry("a", "b", "first"), 1)
        stack.push(UndoRedoStack.Entry("b", "c", "second"), 1)

        val undo = stack.undo("c")!!
        assertEquals("b", undo.state)
        assertEquals("second", undo.entry.label)
        assertEquals(1, stack.redoSize)

        val redo = stack.redo("b")!!
        assertEquals("c", redo.state)
        assertEquals(0, stack.redoSize)

        stack.undo("c")
        stack.push(UndoRedoStack.Entry("b", "branch", "branch"), 1)
        assertEquals(0, stack.redoSize)
        assertEquals(listOf("second"), discarded)
    }

    @Test
    fun `trim keeps the newest usable entry`() {
        val stack = UndoRedoStack<Int>()
        repeat(4) { stack.push(UndoRedoStack.Entry(it, it + 1, "$it"), 10) }
        stack.trim(maxEntries = 2, maxBytes = 20)
        assertEquals(2, stack.undoSize)
        assertEquals(3, stack.undo(4)!!.entry.before)
    }

    @Test
    fun `empty history returns null`() {
        val stack = UndoRedoStack<Int>()
        assertNull(stack.undo(0))
        assertNull(stack.redo(0))
    }
}
