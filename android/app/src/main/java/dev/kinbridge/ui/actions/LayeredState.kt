package dev.kinbridge.ui.actions

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What is known, and laid over it what was just done and is not known to the host yet. Everything read meanwhile changes only what lies
 * underneath, so nothing that was removed comes back for a moment. A layer is put on again after every reading: applied twice, it must come
 * to the same.
 */
class LayeredState<S>(initial: S) {
    private var known = initial
    private var layers = emptyMap<Long, (S) -> S>()
    private var lastLayer = 0L
    private val shown = MutableStateFlow(initial)
    val state: StateFlow<S> = shown.asStateFlow()
    val value: S get() = shown.value

    fun update(change: (S) -> S) = replace(null, change)

    fun lay(layer: (S) -> S): Long = synchronized(this) {
        layers = layers + (++lastLayer to layer)
        show()
        lastLayer
    }
    /** As if it had never been done. */
    fun lift(layer: Long) = synchronized(this) {
        layers = layers - layer
        show()
    }
    /** Takes the layer away and puts what is known now under it, in one step. */
    fun settle(layer: Long, change: (S) -> S) = replace(layer, change)

    // A long answer is taken apart outside the lock: whoever only wants to show something need not wait for it.
    private fun replace(layer: Long?, change: (S) -> S) {
        while (true) {
            val before = synchronized(this) { known }
            val after = change(before)
            if (layer == null && after === before) return
            synchronized(this) {
                if (known === before) {
                    known = after
                    if (layer != null) layers = layers - layer
                    show()
                    return
                }
            }
        }
    }
    private fun show() { shown.value = layers.values.fold(known) { state, layer -> layer(state) } }
}
