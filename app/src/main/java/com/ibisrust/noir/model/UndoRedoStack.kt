package com.ibisrust.noir.model

/** A small, Android-independent undo/redo stack. */
class UndoRedoStack<T>(
    private val onDiscard: (Entry<T>) -> Unit = {}
) {
    data class Entry<T>(val before: T, val after: T, val label: String)
    data class Move<T>(val state: T, val entry: Entry<T>)

    private data class Node<T>(val entry: Entry<T>, val weight: Long)

    private val undoNodes = ArrayList<Node<T>>()
    private val redoNodes = ArrayList<Node<T>>()
    private var weightedBytes = 0L

    val undoSize: Int get() = undoNodes.size
    val redoSize: Int get() = redoNodes.size
    val canUndo: Boolean get() = undoNodes.isNotEmpty()
    val canRedo: Boolean get() = redoNodes.isNotEmpty()

    fun push(entry: Entry<T>, weight: Long = 0L) {
        discardRedo()
        val safeWeight = maxOf(0L, weight)
        undoNodes.add(Node(entry, safeWeight))
        weightedBytes += safeWeight
    }

    fun undo(current: T): Move<T>? {
        if (undoNodes.isEmpty()) return null
        val node = undoNodes.removeAt(undoNodes.lastIndex)
        redoNodes.add(0, node)
        return Move(node.entry.before, node.entry)
    }

    fun redo(current: T): Move<T>? {
        if (redoNodes.isEmpty()) return null
        val node = redoNodes.removeAt(0)
        undoNodes.add(node)
        return Move(node.entry.after, node.entry)
    }

    fun trim(maxEntries: Int, maxBytes: Long) {
        require(maxEntries >= 1) { "History must retain at least one entry" }
        while (undoNodes.size > 1 &&
            (undoNodes.size > maxEntries || weightedBytes > maxOf(0L, maxBytes))) {
            val node = undoNodes.removeAt(0)
            weightedBytes -= node.weight
            onDiscard(node.entry)
        }
    }

    fun allEntries(): List<Entry<T>> {
        val result = ArrayList<Entry<T>>(undoNodes.size + redoNodes.size)
        for (node in undoNodes) result += node.entry
        for (node in redoNodes) result += node.entry
        return result
    }

    fun clear() {
        while (undoNodes.isNotEmpty()) {
            val node = undoNodes.removeAt(undoNodes.lastIndex)
            weightedBytes -= node.weight
            onDiscard(node.entry)
        }
        discardRedo()
    }

    private fun discardRedo() {
        while (redoNodes.isNotEmpty()) {
            val node = redoNodes.removeAt(redoNodes.lastIndex)
            weightedBytes -= node.weight
            onDiscard(node.entry)
        }
    }
}
