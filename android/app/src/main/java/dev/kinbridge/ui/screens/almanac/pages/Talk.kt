package dev.kinbridge.ui.screens.almanac.pages

import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.Words
import java.time.Instant
import java.time.ZoneId

/** What one would say about this page to begin with. */
internal fun Leaf.talkAbout(now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val name = title(now, zone).trimEnd('。', '，', '；', ' ')
    return when (this) {
        is Leaf.Made -> "讲讲「$name」是怎么做出来的吧。"
        is Leaf.Wandered -> "想听你多说说「$name」。"
        is Leaf.Wished -> "你想要的「$name」，说来听听。"
        is Leaf.Noted, is Leaf.Found -> "你记着的这句「$name」，多说一点。"
        is Leaf.OneSticker -> "这张「$name」，你一般什么时候用？"
        is Leaf.StickerSheet -> "最近你最喜欢用哪张表情？"
        is Leaf.FromDiary -> "我看了你写的「$name」。"
        is Leaf.Posted -> letter.written?.let { "我拆开了${Words.sayDate(Instant.ofEpochMilli(it).atZone(zone).toLocalDate())}写的那封信。" } ?: "我拆开了那封信。"
        is Leaf.Dreamt -> "你${at?.let { nightSays(it, now, zone) } ?: "那天夜里"}梦见「${name.replace(dreamt, "")}」，后来呢？"
        is Leaf.OfHer -> "你说自己「$name」，是怎么想到的？"
        is Leaf.Herself -> "说说你眼里的自己吧。"
        is Leaf.Guessed -> "你猜「$name」，为什么这么猜？"
        is Leaf.Glimpsed -> if (kind == PageKind.DIARY) "我看了你写的「$name」。" else "想听你多说说「$name」。"
    }
}

/** She says it herself often enough: 我梦见了一座楼梯. */
private val dreamt = Regex("^我?又?梦[见到]了?")
