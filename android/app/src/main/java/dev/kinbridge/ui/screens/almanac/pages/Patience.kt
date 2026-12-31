package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.Waiting
import kotlinx.coroutines.delay

/** There is nothing of this kind, or not yet. */
@Composable
internal fun NothingHere(kind: PageKind?, link: LinkState, write: () -> Unit, add: () -> Unit) = Patiently(4, link) {
    when (kind) {
        null -> Empty("暂无内容")
        PageKind.CREATION -> Empty("暂无手作")
        PageKind.OUTING -> Empty("暂无探索记录")
        PageKind.STICKER -> Empty("暂无表情", action = "添加表情", onAction = add)
        PageKind.DIARY -> Empty("她还没写过日记。")
        PageKind.LETTER -> Empty("暂无时光信", action = "写时光信", onAction = write)
        PageKind.DREAM -> Empty("她还没梦见什么。")
        PageKind.NOTE -> Empty("暂无便签")
        PageKind.TRAIT -> Empty("暂无性格特质")
    }
}

/** An answer that takes longer than this is most likely none. */
private const val SureMs = 2_600L

/** Why nothing can be known just now, and what comes when it can. Null while she can be asked. */
internal fun LinkState.excuse(then: String = "查看内容"): String? = when (this) {
    LinkState.ONLINE -> null
    LinkState.MAC_OFFLINE -> "电脑离线，恢复连接后可$then。"
    else -> "恢复连接后可$then。"
}

/**
 * What is not there is only not there yet for the first moment: the page is read when one comes, and
 * nobody tells when that is done. And while she cannot be asked, nobody knows that there is nothing.
 */
@Composable
internal fun Patiently(lines: Int, link: LinkState, nothing: @Composable () -> Unit) {
    var isSure by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(SureMs); isSure = true }
    val excuse = link.excuse()
    when {
        !isSure -> Waiting(Modifier.padding(12.dp, 14.dp), lines)
        excuse != null -> Empty(excuse)
        else -> nothing()
    }
}
