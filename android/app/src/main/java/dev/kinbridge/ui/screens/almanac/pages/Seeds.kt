package dev.kinbridge.ui.screens.almanac.pages

/** Chance that hangs on a page: its picture is the same today and tomorrow, and the same as in the browser. */
internal class Dice(id: String) {
    private var seed = seedOf(id)
    fun roll(): Float {
        seed = seed * 16807 % Prime
        return (seed.toDouble() / Prime).toFloat()
    }

    companion object {
        private const val Prime = 2147483647L
        fun seedOf(id: String): Long = id.fold(7L) { seed, letter -> (seed * 31 + letter.code) % Prime }.takeIf { it != 0L } ?: 7L
    }
}
