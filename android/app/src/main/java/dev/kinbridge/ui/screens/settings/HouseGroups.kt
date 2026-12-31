package dev.kinbridge.ui.screens.settings

import dev.kinbridge.ui.HousePage

/** The list, group by group. What stands in none of them has a switch of its own at the end. */
internal enum class HouseGroup(val label: String, vararg val pages: HousePage) {
    KIN("Kin", HousePage.HERSELF, HousePage.RHYTHM),
    OUTSIDE("外观与环境", HousePage.PLACE, HousePage.COLOUR),
    TOUCH("连接与通道", HousePage.CHATS, HousePage.RELAY),
    SAFE("系统与隐私", HousePage.HEALTH, HousePage.PHONE, HousePage.PRIVACY),
}

/** One line of a page that can be asked for by name; [also] is what else it answers to, the old names among them. */
internal enum class Find(val page: HousePage, val label: String, val also: String = "") {
    CHARACTER(HousePage.HERSELF, "Kin 人设", "她是谁 写写她是谁 人设 设定 性子 名字 说话"),
    HABITS(HousePage.HERSELF, "功能开关", "她是谁 平日里 做梦 日记 回信 纪念日 便签 样子 功能 特性"),
    PACE(HousePage.RHYTHM, "后台思考频率", "作息 多久想起你一次 心跳 节律 节奏 勤一点 刚好 少一点 活跃 均衡 省着点"),
    ANSWERS(HousePage.RHYTHM, "允许延迟回复", "作息 可以晚点再回你 回复 每次都回 自主"),
    TIRES(HousePage.RHYTHM, "启用精力消耗", "作息 让她会累 精力 疲劳 休息"),
    WHERE(HousePage.PLACE, "当前位置", "景和天气 你们在哪儿 位置 定位 城市 预警 实况 日出日落 日照"),
    PLACES(HousePage.PLACE, "场景选择", "景和天气 六处景 四季 场景 蒲公英 花野 清溪 白桦 银杏 雪湖"),
    TRAFFIC(HousePage.PLACE, "仅在非计费网络下载场景", "节省移动流量 景和天气 流量省着用 移动数据 下载 节省"),
    HOUR(HousePage.PLACE, "时间模拟", "景和天气 钟点 昼夜 时间 天色 日出 日落 月亮"),
    WEATHER(HousePage.PLACE, "模拟天气", "景和天气 窗外的天气 晴 阴 雨 雪 雾 霾 沙尘"),
    SERVICE(HousePage.PLACE, "天气数据源", "景和天气 天气从哪儿来 和风天气 Open-Meteo 钥匙 密钥 私钥 API Host JWT Key kid sub iss 测试"),
    WAY(HousePage.COLOUR, "主题色彩", "颜色和玻璃 颜色从哪儿来 配色 主题 色彩 跟着窗外 自己选 一年的颜色 玻璃珠"),
    TINT(HousePage.COLOUR, "自定义颜色", "颜色和玻璃 调一种颜色 色相 鲜艳 影子 浓淡 强度"),
    FONT(HousePage.COLOUR, "字体", "颜色和玻璃 字体 字迹 手写 沐瑶 沐光手笺 随心手写 晴日手笺 站酷快乐体 霞鹜文楷 文楷 楷体 纯净黑体 黑体 同步"),
    GLASS(HousePage.COLOUR, "玻璃材质", "颜色和玻璃 玻璃 材质 透亮 磨砂 纸面 清透 实色"),
    STILL(HousePage.COLOUR, "减少动态效果", "颜色和玻璃 少动一点 动效 动画 减少动态"),
    ICON(HousePage.COLOUR, "桌面图标", "颜色和玻璃 桌面上的图标 四季 春 夏 秋 冬"),
    LINKS(HousePage.CHATS, "微信与飞书", "微信 和 飞书 聊天软件和声音 聊天软件 渠道 连接"),
    VOICE(HousePage.CHATS, "语音播报", "聊天软件和声音 她的声音 语音 试听 音色 朗读"),
    ADDRESS(HousePage.RELAY, "中转地址", "怎么连上她 从哪儿找她 中继 VPS 地址 HTTPS 端口"),
    KEYS(HousePage.RELAY, "访问密钥", "怎么连上她 进门的钥匙 令牌 Token 凭据 证书 指纹 JSON 剪贴板 导入 测试 连接"),
    REST(HousePage.HEALTH, "暂停后台", "健康 让她歇一会儿 冻结 解冻 暂停 叫醒"),
    CHECK(HousePage.HEALTH, "运行状态", "健康 她好不好 体检 状态"),
    MISSING(HousePage.PHONE, "后台保活与权限", "手机上的健康 她找得到你吗 保活 权限 通知 电池 后台 自启动 使用情况 手表 心率 Health Connect 日常健康 常用地点 住宅 工作地点"),
    CHIMES(HousePage.PHONE, "通知频道", "手机上的健康 怎么叫你 通知 频道 铃声 提醒"),
    TOLD(HousePage.PRIVACY, "同步手机状态", "手机上的隐私 告诉她手机的近况 遥测 同步 上报 多久"),
    PLACE_TOLD(HousePage.PRIVACY, "位置共享", "手机上的隐私 在哪里 定位 位置 精确 粗略 后台"),
    APPS_TOLD(HousePage.PRIVACY, "应用使用统计", "手机上的隐私 用了哪些应用 黑名单 屏蔽 不算进去"),
    LOCKED(HousePage.PRIVACY, "锁屏隐藏消息内容", "手机上的隐私 锁屏上不写内容 通知 隐藏"),
    SENT(HousePage.PRIVACY, "查看上报内容", "手机上的隐私 看看到底发了什么 预览 内容 原文"),
}

private fun wordsOf(asked: String) = asked.trim().split(' ', '，', ',').filter(String::isNotBlank)

/** The switch at the end of the list is meant. It is found there, on or off, and not on a page. */
internal fun asksForCompanion(asked: String): Boolean =
    wordsOf(asked).let { words -> words.isNotEmpty() && words.all { "${HousePage.COMPANION.label} 蓝牙 手表 心率 急停".contains(it, ignoreCase = true) } }

/** Every line that answers to all the words of [asked]. One whose own name is meant stands before one that only knows the word. */
internal fun findsFor(asked: String, pages: Collection<HousePage> = HousePage.entries): List<Find> {
    val words = wordsOf(asked)
    if (words.isEmpty()) return emptyList()
    fun Find.isNamed() = words.all { label.contains(it, ignoreCase = true) || page.label.contains(it, ignoreCase = true) }
    return Find.entries
        .filter { one -> one.page in pages && words.all { "${one.label} ${one.also} ${one.page.label}".contains(it, ignoreCase = true) } }
        .sortedBy { !it.isNamed() }
}
