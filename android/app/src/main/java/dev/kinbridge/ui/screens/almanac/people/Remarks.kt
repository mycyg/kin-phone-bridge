package dev.kinbridge.ui.screens.almanac.people

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.kinbridge.ui.Ref

/** What you note about somebody for yourself. It never leaves this phone. */
@Stable
internal class Remark(context: Context, private val about: Ref) {
    private val kept = context.getSharedPreferences("kin_remarks", Context.MODE_PRIVATE)
    var text by mutableStateOf(kept.getString(about.raw, null).orEmpty())
        private set

    fun keep(words: String) {
        text = words.trim()
        kept.edit().apply { if (text.isEmpty()) remove(about.raw) else putString(about.raw, text) }.apply()
    }
}

@Composable
internal fun rememberRemark(about: Ref): Remark {
    val context = LocalContext.current.applicationContext
    return remember(about) { Remark(context, about) }
}
