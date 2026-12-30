package dev.kinbridge.ui.screens.studio

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.Ref

/** What this phone knows of the talk in one room: whom the next words are for, what has just been said, how far one has read. */
@Stable
internal class RoomTalk {
    /** Null for Kin, who leads. */
    var to: Ref? by mutableStateOf(null)
        private set

    /** The next words say why not. */
    var isWhy by mutableStateOf(false)
    val echoes = mutableStateListOf<Echo>()

    /** The no that a reason can still be given for. */
    var lastNo: Long? by mutableStateOf(null)
        private set

    /** The latest line one has seen. */
    var seen by mutableLongStateOf(-1L)

    /** Grows whenever the field should have the keyboard. */
    var calls by mutableIntStateOf(0)
        private set

    /** What is being written: kept while the room is left, and at hand at once, so that the keyboard never waits for it. */
    var text by mutableStateOf("")
    private var lastId = 0L

    fun address(helper: Ref?, writes: Boolean = true) {
        to = helper
        isWhy = false
        if (writes) calls++
    }

    fun explain(asker: Ref?) {
        to = asker
        isWhy = true
        calls++
    }

    fun said(text: String, to: Helper?): Echo.Said {
        isWhy = false
        lastNo = null
        return Echo.Said(++lastId, System.currentTimeMillis(), text, to).also(echoes::add)
    }

    fun decided(ok: Boolean, says: String, asked: Ref): Echo.Decided {
        val echo = Echo.Decided(++lastId, System.currentTimeMillis(), ok, says, asked)
        echoes.add(echo)
        lastNo = echo.id.takeIf { !ok }
        return echo
    }

    /** It did not arrive after all. */
    fun takeBack(echo: Echo) {
        echoes.remove(echo)
        if (lastNo == echo.id) lastNo = null
    }
}
