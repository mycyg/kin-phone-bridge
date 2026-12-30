package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.kinbridge.ui.glass.Unfold

/** Where each paper lies, so that what grew out of it finds back to it. */
@Stable
internal class Places {
    private val known = HashMap<String, Unfold>()
    var open: Unfold? by mutableStateOf(null)
        private set

    fun of(key: String): Unfold = known.getOrPut(key) { Unfold() }

    fun openFrom(key: String) { open = of(key) }

    /** The pane is over [key] now: that paper leaves its place for it, and the last one lies there again. */
    suspend fun moveTo(key: String) {
        val next = of(key)
        val last = open
        if (next === last) return
        last?.share = 0f
        // One layout, so that the paper has said where it lies.
        withFrameNanos { }
        withFrameNanos { }
        if (last != null) next.share = 1f
        open = next
        // The pane takes its new place up when it is composed again; closed before that it would leave this paper out of sight.
        withFrameNanos { }
        withFrameNanos { }
    }

    /** No pane is open any more: every paper lies where it belongs. */
    fun settle() = known.values.forEach { if (it.share != 0f) it.share = 0f }
}
