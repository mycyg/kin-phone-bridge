package dev.kinbridge.ui.screens.almanac.memory

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.TidyItem

private const val KeptForMs = 60L * 86_400_000

/** What one night put away, and when. Without its words it is from an earlier visit. */
internal data class PutAway(val item: TidyItem, val at: Long)

/** What the night put away can come back, also days later. The phone keeps the numbers for offline use; the words only while the app is open. */
@Stable
internal object PutAwayShelf {
    private var isRead = false
    var items by mutableStateOf(emptyList<PutAway>())
        private set

    private fun kept(context: Context) = context.applicationContext.getSharedPreferences("kin_put_away", Context.MODE_PRIVATE)

    fun open(context: Context, now: Long) {
        if (isRead) return
        isRead = true
        val old = kept(context).all.mapNotNull { (id, at) -> (at as? Long)?.takeIf { now - it < KeptForMs }?.let { PutAway(TidyItem(Ref(id), "", null, Ref(id)), it) } }
        items = items + old.filter { one -> items.none { it.item.back == one.item.back } }.sortedByDescending { it.at }
    }

    fun restoreList(rows: List<TidyItem>) {
        items = rows.map { PutAway(it, System.currentTimeMillis()) }
    }

    fun put(context: Context, away: List<TidyItem>, now: Long) {
        val new = away.filter { it.back != null && items.none { old -> old.item.back == it.back } }.map { PutAway(it, now) }
        if (new.isEmpty()) return
        items = new + items
        kept(context).edit().apply { new.forEach { putLong(it.item.back!!.raw, it.at) } }.apply()
    }

    fun take(context: Context, away: List<PutAway>) {
        items = items - away.toSet()
        kept(context).edit().apply { away.forEach { remove(it.item.back!!.raw) } }.apply()
    }

    /** It could not be brought back after all. */
    fun back(context: Context, away: List<PutAway>) {
        items = (away + items).sortedByDescending { it.at }
        kept(context).edit().apply { away.forEach { putLong(it.item.back!!.raw, it.at) } }.apply()
    }
}
