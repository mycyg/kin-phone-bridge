package dev.kinbridge.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

// What the helpers want to do and what they are at. The web says the same in lg/words/tools.ts, by the same rules under the same names.

/** What a tool is for, by the names that tools have in Claude Code, Codex, Antigravity and Gemini. The first that fits counts. [somehow] is for a request of which only that is certain, and [deed] which one it is. */
internal enum class Craft(names: String, val does: String, val somehow: String, val deed: ActKind) {
    RUN("""(?:^|_)(?:bash|z?sh|shell|ssh|exec|execute|terminal|command|cmd|powershell|git)(?:_|$)""", "跑一条命令", "运行一条命令", ActKind.RUN),
    DROP("""(?:^|_)(?:delete|remove|unlink|rm)(?:_|$)""", "删文件", "删掉一样东西", ActKind.DROP),
    MOVE("""(?:^|_)(?:move|rename)(?:_|$)""", "挪文件", "挪一个文件", ActKind.MOVE),
    WEB("""web_?search|search_?web|google""", "上网查", "上网查东西", ActKind.READ),
    NET("""(?:^|_)(?:fetch|webfetch|https?|url|browse|browser|network|download|upload|curl)(?:_|$)""", "看网页", "连到网上", ActKind.LINK),
    DATA("""(?:^|_)(?:sql|query|database|db)(?:_|$)""", "查数据库", "用一下数据库", ActKind.RUN),
    WRITE("""(?:^|_)(?:patch|edit|write|replace|notebook|create_file|update_file)(?:_|$)|^(?:update|create)$""", "改文件", "改一个文件", ActKind.WRITE),
    READ("""(?:^|_)(?:read|view|cat|open)(?:_|$)""", "看文件", "看一个文件", ActKind.READ),
    FIND("""(?:^|_)(?:grep|glob|find|search|list|ls|explore)(?:_|$)""", "找文件", "找文件", ActKind.READ),
    SEND("""(?:^|_)(?:mail|email|message|sms|notify)(?:_|$)""", "发消息", "发一条消息", ActKind.SEND);
    private val names = pattern(names)

    companion object {
        private val ofAServer = pattern("^mcp__.+?__")
        private val nextWord = pattern("""([a-z\d])([A-Z])""")
        /** web_fetch, out of WebFetch or mcp__browser__web-fetch. */
        fun inOneCase(tool: String): String = tool.swap(ofAServer, "").swap(nextWord, "$1_$2").replace('-', '_').lowercase()
        fun of(name: String): Craft? = entries.find { it.names.containsMatchIn(name) }
    }
}

/** What may stand after 正在 and after 想. */
private object Verbs {
    private val long = ("整理 阅读 查看 查阅 查询 查证 查找 查清 查对 查账 搜索 搜集 检索 检查 检验 检测 核对 核实 核算 核查 对比 对照 对账 比较 比对 计算 统计 分析 解析 运行 执行 启动 测试 测量 验证 " +
        "重放 回放 重跑 重试 重启 重建 重写 重构 重做 重装 重载 重连 重新 重置 重命名 构建 编译 打包 部署 发布 下载 上传 安装 卸载 升级 更新 翻译 绘制 生成 拟合 模拟 预测 估算 推算 推导 " +
        "收集 采集 汇总 归纳 归类 归档 总结 概括 梳理 清理 清空 清除 清点 清洗 删除 删掉 移除 移动 迁移 合并 提交 推送 推到 拉取 同步 连接 连到 访问 读取 写入 写回 加载 载入 导出 导入 转换 转成 " +
        "压缩 解压 扫描 抓取 爬取 处理 排查 定位 调试 调整 调用 调查 优化 格式化 标注 标记 分类 分组 分配 拆分 切分 排序 排版 筛选 过滤 提取 渲染 训练 评估 评审 复核 复查 审阅 审查 审核 校对 校验 校准 " +
        "润色 起草 草拟 撰写 编写 编辑 编排 修改 修复 修补 修正 修订 修剪 修理 规划 设计 思考 考虑 琢磨 斟酌 推敲 探索 浏览 翻看 翻阅 打开 关闭 关掉 停止 停掉 暂停 恢复 备份 还原 回滚 撤销 撤回 取消 " +
        "监听 监控 观察 盯着 补充 补齐 补上 补全 添加 增加 加上 加入 创建 新建 搭建 建立 初始化 配置 设置 切换 切到 替换 更换 更正 追踪 跟踪 跟进 询问 请教 讨论 商量 协调 安排 通知 发送 发出 回复 回答 " +
        "购买 支付 预订 应用 接入 接上 复制 改名 换成 改成 改写 做成 了解 学习 研究 尝试 试着 试验 完善 细化 简化 缩小 放大 裁剪 剪辑 录制 播放 朗读 抄写 列出 罗列 拼接 组装 联网 联系 上网 使用 获取 " +
        "开启 结束 挑选 选择 解决 理清 理顺 画出 算出 找出 挪动 覆盖 开放 上线 登录 注册 注销 订阅 转发 引用 记下 记录 保存 收拾 等待 准备 确认 锁定 解锁 授权").split(' ').toSet()
    /** 读, but not 读数: verbs of one sign, and the signs that make another word of them. */
    private val short = ("读数者音 看来似法样起上 写法手 改动进善革 查无 找到不齐 比平较如例分起赛特 算法力 跑道 测量点 画面质布风 译文者 修 删 搬 抄 拉 推荐进特 传感统说输 连续同接着 停电车机 装置饰 拆 编号码剧 数据字值量组学目 听说众 " +
        "想法来必起 学生校期 做法 搭 换行 挪 抓 爬 扫 问题卷 催 试图剂卷题 等级比号额你着会 盯 挑战 选项手择 翻倍 存在量储款 剪 切 理由论解想 收到入件据 建议筑 给定出 清单晰楚晨 叫做 取决消 用户时量途处例 拟")
        .split(' ').associate { it[0] to it.drop(1) }

    /** The verb a text begins with, or null: 整理 out of 整理照片, but not 对照 out of 对照组. */
    fun at(text: String): String? = when {
        text.getOrNull(2)?.let { it in "组器员者率仪师" } == true -> null
        text.take(3) in long -> text.take(3)
        text.take(2) in long -> text.take(2)
        else -> null
    } ?: text.take(1).takeIf { it.isNotEmpty() && short[it[0]]?.contains(text.getOrElse(1) { ' ' }) == false }
}

/** The kinds of deeds, and how a helper's own sentence speaks of each. One that speaks of something else is not believed. */
internal enum class ActKind(spoken: String) {
    DROP("删|清|去掉|移除|丢"), MOVE("移|挪|搬|改名|命名|复制|拷|备份|归档|放|收"), WRITE("写|改|更新|修|加|补|建|存|换|整理|生成|调整|设|应用|记"),
    READ("看|读|查|找|搜|列|翻|核对|确认|了解|分析|比"), INSTALL("装|升级|更新|补齐"), CHECK("测|检|验|查|构建|编译|打包|跑|运行|格式"),
    START("启动|打开|开启|运行|跑|开始"), STOP("停|关|结束"), RESTART("重启|重新启动|重新加载|重载"), SAVE("提交|保存|存|记"), PUSH("推|同步|上传|提交"),
    PULL("拉|更新|同步|下载|合|切|取"), LINK("连|访问|请求|下载|获取|取|查|看|拉|读|抓|调用|浏览|打开|同步"), SEND("发|传|提交|请求|调用|通知|写|同步|买|订|付|回复|留言|评论|登记|预约|报"), ALLOW("权限|运行"),
    /** Nobody can see from here what a script will do. */
    RUN("");
    private val words = spoken.split('|').filter(String::isNotEmpty)
    /** Whether a helper's own words speak of it. Whoever only wants to look does not change anything. */
    fun isMeantBy(wish: String) = this == RUN || words.any { it in wish } && (this == READ || this == LINK || this == CHECK || !looks.containsMatchIn(wish))

    private companion object {
        val looks = pattern("^(?:看|读|阅|查|找|搜|浏览|翻[看阅找]|了解|核对|确认|检[查索]|分析|比[较对]|列)")
    }
}

/** [does] is empty where nobody can tell. [isGrave]: it cannot be undone or reaches where nothing of the task lies, so nobody should have to look for it. [at] is the other computer it reaches. */
private class Act(val deed: ActKind, val does: String, val isGrave: Boolean = false, val at: String = "")
/** Where a script runs, and the folders that belong to the task. */
private data class Here(val cwd: String = "", val roots: List<String> = emptyList(), val depth: Int = 0)

/** Takes scripts and patches apart and says what they would do, read after 想: 删掉 data 这个文件夹. Only what is certain is said. */
private object Commands {
    val unclear = Act(ActKind.RUN, "")
    val hidden = Act(ActKind.RUN, "", true)
    /** Nobody can say in one sentence what a longer script does. */
    const val LONGEST = 20_000
    private const val LONGEST_LINE = 4_000

    private fun beside(vararg pieces: String?) = Words.beside(*pieces)

    // The shell

    /** In place of what only the shell knows, such as a variable. */
    private const val UNSEEN = "\u0000"
    /** One command of a script: its words, the files it writes and the one it reads, what is poured into it, and what else runs inside of it. */
    private class Step(val isPiped: Boolean) {
        val words = mutableListOf<String>()
        val into = mutableListOf<String>()
        var out = ""
        var fed = ""
        val inside = mutableListOf<String>()
    }

    /** Where the bracket closes that was opened before [from]. */
    private fun closing(text: String, from: Int): Int {
        var depth = 1
        var i = from
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i++
                '\'' -> i = maxOf(i, text.indexOf('\'', i + 1))
                '(' -> depth++
                ')' -> if (--depth == 0) return i
            }
            i++
        }
        return text.length
    }

    /** <<EOF, > file or 2>&1, what ends a command, and a gap. */
    private val signs = pattern("""^(?:<<-?[ \t]*["']?([A-Za-z_]\w*)["']?|(&?>>?(?:&(?![\d-]))?|<<<|<>?)\|?(&[\d-])?|(&&|\|\||\|&?|;+|&|[()]|\r?\n)|([ \t]+))""")
    private val variable = pattern("""^\$(?:\{(\w+)[^}]*\}|(\w+|[@*#?\$!-])|(?='))""")
    private val aDigit = pattern("""\d""")
    /** Takes a script apart as the shell would. */
    private fun stepsOf(script: String): List<Step> {
        val steps = mutableListOf<Step>()
        val unfed = mutableListOf<Pair<Step, String>>()
        var step = Step(false)
        var word: StringBuilder? = null
        var file = ""
        var isQuoted = false
        var i = 0
        fun ahead() = script.substring(i, minOf(i + 99, script.length))
        fun add(text: String) { word = (word ?: StringBuilder()).append(text) }
        fun upTo(sign: Char, from: Int) = script.indexOf(sign, from).let { if (it < 0) script.length else it }
        fun endWord() {
            val said = word?.toString() ?: return
            if ('>' in file) step.into += said else if (file == "<<<") step.fed = said else if (file.isNotEmpty()) step.out = said else step.words += said
            word = null
            file = ""
        }
        fun endStep(isPiped: Boolean) {
            endWord()
            val isEmpty = step.words.isEmpty() && step.into.isEmpty() && step.inside.isEmpty()
            if (!isEmpty) steps += step
            step = Step(isPiped || isEmpty && step.isPiped)
        }
        while (i < script.length) {
            val sign = script[i]
            val next = script.getOrNull(i + 1)?.toString().orEmpty()
            if (sign == '\\') {
                if (next != "\n") add(if (isQuoted && (next.isEmpty() || next !in "\"\\$`")) "$sign$next" else next)
                i += 2
            } else if (sign == '"') {
                isQuoted = !isQuoted
                add("")
                i++
            } else if (sign == '`' || next == "(" && (sign == '$' || !isQuoted && sign in "<>")) {
                val from = if (sign == '`') i + 1 else i + 2
                val to = if (sign == '`') upTo('`', from) else closing(script, from)
                if (script.getOrNull(from) != '(') step.inside += script.substring(from, to)
                add(UNSEEN)
                i = to + 1
            } else if (sign == '$') {
                val found = variable.find(ahead())
                val name = found?.let { it.groupValues[1] + it.groupValues[2] }.orEmpty()
                add(when (name) { "HOME" -> "~"; "PWD" -> "."; "" -> ""; else -> UNSEEN })
                i += maxOf(1, found?.value.orEmpty().length)
            } else if (sign == '\'' && !isQuoted) {
                val to = upTo(sign, i + 1)
                add(script.substring(i + 1, to))
                i = to + 1
            } else if (sign == '#' && !isQuoted && word == null) i = upTo('\n', i)
            else if (isQuoted || sign !in "<>&|;() \t\r\n") {
                add("$sign")
                i++
            } else {
                val (all, end, redirect, aside, stop) = signs.find(ahead())?.groupValues ?: listOf("$sign", "", "", "", "")
                i += all.length
                if (end.isNotEmpty()) unfed += step to end
                else if (redirect.isNotEmpty()) {
                    if (word?.matches(aDigit) == true) word = null // the 2 of 2>
                    endWord()
                    if (aside.isEmpty()) file = redirect
                } else if (stop.isNotEmpty()) {
                    endStep(isPiped = stop == "|" || stop == "|&")
                    if (stop.endsWith('\n')) {
                        for ((taker, last) in unfed) {
                            val rest = script.drop(i)
                            val over = Regex("^\\s*$last\\s*$", RegexOption.MULTILINE).find(rest)
                            taker.fed = rest.take(over?.range?.first ?: rest.length)
                            i += over?.let { it.range.last + 1 } ?: rest.length
                        }
                        unfed.clear()
                    }
                } else if (all[0] == ' ' || all[0] == '\t') endWord() else add(all)
            }
        }
        endStep(false)
        return steps
    }

    private class Sifted(private val flags: Map<String, String>, val names: List<String>) {
        fun has(vararg any: String) = any.any(flags::containsKey)
        fun valueOf(vararg any: String) = any.firstNotNullOfOrNull(flags::get)
    }
    private val longFlag = pattern("""--?([\w-]{2,})(?:=([\s\S]*))?""")
    private fun isFlag(word: String) = word.length > 1 && word[0] == '-'
    /** -rf is r and f, --force is force. What [takes] names has its value in the word behind it. */
    private fun sift(words: List<String>, takes: Regex? = null): Sifted {
        val flags = mutableMapOf<String, String>()
        val names = mutableListOf<String>()
        fun set(flag: String, value: String) { flags[flag] = listOf(flags[flag].orEmpty(), value).filter(String::isNotEmpty).joinToString("\n") }
        fun hasValue(flag: String) = takes?.matches(flag) == true
        var i = 0
        while (i < words.size) {
            val word = words[i]
            val (long, given) = longFlag.matchEntire(word)?.let { it.groupValues[1] to it.groups[2]?.value } ?: (null to null)
            if (word == "--") return Sifted(flags, names + words.drop(i + 1))
            if (!isFlag(word)) names += word
            else if (long != null && (word.startsWith("--") || hasValue(long))) set(long, given ?: if (hasValue(long)) words.getOrElse(++i) { "" } else "")
            else for (at in 1 until word.length) {
                val flag = word[at].toString()
                if (hasValue(flag)) {
                    set(flag, word.drop(at + 1).ifEmpty { words.getOrElse(++i) { "" } })
                    break
                }
                set(flag, "")
            }
            i++
        }
        return Sifted(flags, names)
    }
    /** The words behind a program, its own options and [own] words more. */
    private fun behind(words: List<String>, takes: Regex? = null, own: Int = 0): List<String> {
        var at = 1
        while (at < words.size && isFlag(words[at]) && words[at] != "--") at += if (takes?.matches(words[at].removePrefix("-").removePrefix("-")) == true) 2 else 1
        at += own
        return words.drop(if (words.getOrNull(at) == "--") at + 1 else at)
    }

    // Files

    private val absolute = pattern("""^(?:[/~]|[A-Za-z]:\\)""")
    fun isAbsolute(path: String) = absolute.containsMatchIn(path)
    /** The whole path of what a script names from where it stands. */
    private fun placed(cwd: String, path: String): String {
        val parts = mutableListOf<String>()
        for (part in (if (isAbsolute(path)) path else "$cwd/$path").split('/')) {
            if (part == ".." && parts.lastOrNull() !in setOf(null, "", "..")) parts.removeAt(parts.lastIndex)
            else if (part != "." && (part.isNotEmpty() || parts.isEmpty())) parts += part
        }
        return parts.joinToString("/")
    }
    private val nobodys = pattern("""^(?:/private)?/tmp(?:/|$)|^/dev/|^/var/folders/""")
    private val theComputers = pattern("^(?:~|/(?:etc|usr|bin|sbin|opt|var|root|Library|System|Applications)(?:/|$))")
    private val upAndOut = pattern("""^/?\.\.""")
    /** Outside of the task's folder. Where nobody said which that is, only what surely belongs to the computer counts. */
    private fun isFar(path: String, here: Here): Boolean {
        val full = placed(here.cwd, path)
        return when {
            full.startsWith(UNSEEN) || nobodys.containsMatchIn(full) -> false
            !isAbsolute(full) || full.startsWith("/..") -> upAndOut.containsMatchIn(full)
            here.roots.isEmpty() -> theComputers.containsMatchIn(full)
            else -> here.roots.none { full == it || full.startsWith("$it/") }
        }
    }
    private val secret = pattern("""(?:^|/)\.(?:ssh|aws|gnupg|kube|netrc|npmrc|env)(?![\w-])|\bid_(?:rsa|ed25519|ecdsa)\b|\.(?:pem|p12|pfx|key|keystore)$|keychain|credential|passw(?:or)?d|shadow$""", RegexOption.IGNORE_CASE)

    private val aName = pattern("""[\p{L}\p{N}._@+-][\p{L}\p{N}._@+() -]{0,47}""")
    private val nobodyNamedIt = pattern("""[.-]+|(?=.*\d)[\da-f-]{12,}""", RegexOption.IGNORE_CASE)
    /** data, hosts, 「旧照片」: the last name of a path, or '' if nobody could read it out. */
    private fun named(path: String): String {
        val name = path.trimEnd('/', '\\').split('/', '\\').last()
        if (!aName.matches(name) || nobodyNamedIt.matches(name)) return ""
        return if (Words.hasHan(name) || ' ' in name) "「$name」" else if (name[0].isLetterOrDigit()) name else " $name"
    }
    private val fileEnd = pattern("""[^./]\.[a-z]\w{0,7}$""", RegexOption.IGNORE_CASE)
    fun isFile(path: String) = fileEnd.containsMatchIn(path)
    private val allOfAKind = pattern("""(?:(.*)/)?\*(\.\w{1,8})?""")
    /** data 这个文件夹, a.txt 和 b.txt 这两个文件, 三个文件, logs 里的 .log 文件, 一些文件. */
    private fun these(paths: List<String>, what: String = "个文件"): String {
        val names = paths.map(::named)
        paths.singleOrNull()?.let(allOfAKind::matchEntire)?.destructured?.let { (folder, ending) ->
            return beside(named(folder).ifEmpty { "这" }, if (ending.isEmpty()) "里的所有东西" else "里的 $ending 文件")
        }
        return when {
            paths.firstOrNull().isNullOrEmpty() || paths.indices.any { names[it].isEmpty() && paths[it].any { sign -> sign in "*?$UNSEEN" } } -> "一些${what.drop(1)}"
            paths.size > 2 || names.any(String::isEmpty) -> Words.howMany(paths.size, what)
            else -> beside(Words.inARow(names), if (names.size > 1) "这两$what" else "这$what")
        }
    }
    private val asThings = pattern(" ?这两?样东西$")
    /** report.md, src 和 tests, 三样东西: the same where nobody can tell a file from a folder. */
    private fun things(paths: List<String>) = these(paths, "样东西").swap(asThings, "")

    const val OUTSIDE = "文件夹外面的"
    fun reads(paths: List<String>, here: Here) = Act(ActKind.READ, beside("看", if (paths.any { isFar(it, here) }) OUTSIDE else "", these(paths)), paths.any(secret::containsMatchIn))
    /** What lies outside of the folder is not the task's to change, so that has to be seen. */
    fun writes(paths: List<String>, here: Here, how: String = "改", what: String = "个文件") = Act(ActKind.WRITE, beside(how, these(paths, what)), paths.any { secret.containsMatchIn(it) || isFar(it, here) })
    /** What nobody should miss: the whole computer, everything one has, this very folder. */
    private val everything = listOf(pattern("""/\*?""") to "电脑里的所有东西", pattern("""~/?\*?""") to "你个人文件夹里的所有东西", pattern("""\./?\*?|\*""") to "这个文件夹里的所有东西")
    fun drops(paths: List<String>, withFolders: Boolean = false): Act {
        val all = everything.find { (names) -> paths.any(names::matches) }?.second
        val what = if (!withFolders || paths.isNotEmpty() && paths.all(::isFile)) "个文件" else if (paths.any(::isFile)) "样东西" else "个文件夹"
        return Act(ActKind.DROP, beside("删掉", all ?: these(paths, what)), true)
    }
    fun dropsThings(paths: List<String>) = Act(ActKind.DROP, beside("删掉", things(paths)), true)
    fun looksInto(folder: String) = Act(ActKind.READ, beside("看", things(listOf(folder)), "里有什么"))
    private val theTrash = pattern("""\.Trash\b""")
    fun moves(how: String, from: List<String>, to: String, here: Here): Act {
        val first = from.firstOrNull().orEmpty()
        val what = beside("把", things(from))
        val goal = named(to)
        val isSame = goal.isNotEmpty() && named(first) == goal
        fun folderOf(path: String) = placed(here.cwd, path).let { it.take(it.lastIndexOf('/') + 1) }
        return when {
            (from + to).any { it.startsWith("/dev/") } -> hidden
            theTrash.containsMatchIn(to) -> Act(ActKind.MOVE, beside(what, "扔进废纸篓"))
            UNSEEN in to && goal.isEmpty() -> Act(ActKind.MOVE, "")
            how == "移到" && from.size == 1 && !isSame && isFile(first) && isFile(to) && folderOf(first) == folderOf(to) -> Act(ActKind.MOVE, beside(what, "改名成", goal))
            else -> Act(ActKind.MOVE, beside(what, how, named(if (isSame) folderOf(to) else to).ifEmpty { "另一个地方" }), isFar(to, here))
        }
    }

    // Addresses

    private const val THIS_COMPUTER = "这台电脑"
    private val host = pattern("""^(?:[a-z][\w+.-]*://)?(?:[^/@\s]*@)?([\w.-]+)(?::\d+)?(?:[/?#:]|$)""", RegexOption.IGNORE_CASE)
    private val itself = pattern("""localhost|127(?:\.\d+){3}|0\.0\.0\.0""", RegexOption.IGNORE_CASE)
    /** The computer an address leads to, or '' when nobody can tell. */
    fun hostOf(address: String): String = host.find(address)?.groupValues?.get(1).orEmpty().let { if (itself.matches(it)) THIS_COMPUTER else it.removePrefix("www.") }
    /** The same, but '' for this one. */
    fun otherOf(address: String): String = hostOf(address).takeIf { it != THIS_COMPUTER }.orEmpty()
    private fun placeOf(address: String) = hostOf(address).let { if (it == THIS_COMPUTER) "这台电脑上的一个服务" else it.ifEmpty { "一个网址" } }
    private val address = pattern("""^[a-z][\w+.-]*://|^(?:(?:[\w-]+\.)+(?:com|org|net|io|dev|cn|ai|co|edu|gov|cloud|local|lan)|localhost|\d+(?:\.\d+){3})(?::\d+)?(?:/|$)|^(?:[\w-]+\.)+[a-z]{2,}:\d+""", RegexOption.IGNORE_CASE)
    fun isAddress(word: String) = address.containsMatchIn(word)
    /** An address that is only looked at, given something, or told to remove something. */
    fun links(address: String, method: String? = null, isGiven: Boolean = false): Act = when {
        method.equals("delete", true) -> Act(ActKind.DROP, beside("让", placeOf(address), "删掉一样东西"), true, otherOf(address))
        isGiven || method?.lowercase() in setOf("post", "put", "patch") -> Act(ActKind.SEND, beside("往", placeOf(address), "发数据"), at = otherOf(address))
        else -> Act(ActKind.LINK, beside("连到", placeOf(address)), at = otherOf(address))
    }
    fun uploads(file: String, address: String) = Act(ActKind.SEND, beside("把", named(file).ifEmpty { "一个文件" }, "传到", placeOf(address)), secret.containsMatchIn(file), otherOf(address))
    /** What comes down goes by the name it is kept under, or by the last one in its address. */
    fun downloads(address: String, goal: String, here: Here): Act {
        val name = named(goal.ifEmpty { nameInAddress.find(address)?.value.orEmpty() })
        return Act(ActKind.LINK, beside("从", placeOf(address), "下载", name.ifEmpty { "一个文件" }), isFar(goal, here), otherOf(address))
    }
    private val curlTakes = pattern("[HdFoTXAuebmwKxCrE]|data.*|header|output|form.*|request|url|user|user-agent|upload-file|json|cookie.*|max-time|retry.*|connect-timeout|write-out|proxy|cacert|cert|key")
    private val wgetTakes = pattern("[OPoUatT]|output-document|directory-prefix|header|post-data|post-file|method|user|password|user-agent|tries|timeout")
    private val aFileSent = pattern("""(?:^|=)@([^;\n-][^;\n]*)""", RegexOption.MULTILINE)
    private val nameInAddress = pattern("""/[^/?#]+\.\w{1,8}(?=[?#]|$)""")
    private fun fetches(isWget: Boolean, words: List<String>, step: Step, here: Here): Act {
        val said = sift(words, if (isWget) wgetTakes else curlTakes)
        val address = said.valueOf("url") ?: said.names.find(::isAddress) ?: said.names.lastOrNull().orEmpty()
        val sent = said.valueOf("d", "data", "data-raw", "data-binary", "data-urlencode", "F", "form", "json", "post-data", "post-file")
        val file = if (isWget) null else said.valueOf("T", "upload-file") ?: aFileSent.find(sent.orEmpty())?.groupValues?.get(1)
        if (!file.isNullOrEmpty()) return uploads(file, address)
        val goal = (if (isWget) said.valueOf("O", "output-document") else said.valueOf("o", "output") ?: step.into.firstOrNull()).orEmpty()
        val isKept = if (isWget) !goal.startsWith('-') else said.has("O", "remote-name") || goal !in setOf("", "-", "/dev/null")
        return if (!isKept || sent != null) links(address, said.valueOf("X", "request", "method"), sent != null) else downloads(address, goal, here)
    }

    // git, services, what is installed

    private val aBranch = pattern("""[\p{L}\p{N}][\p{L}\p{N}._/#-]{0,47}""")
    private val aVersion = pattern("""^HEAD\b|^[\da-f]{7,}$""")
    private fun branch(name: String) = name.takeIf { aBranch.matches(it) && !aVersion.containsMatchIn(it) }.orEmpty()
    private val gitTakes = pattern("[mbBcC]|message|branch|author|date|depth|source")
    private val gitTakesItself = pattern("[Cc]|git-dir|work-tree")
    private val refs = pattern("""^refs/\w+/""")
    private val gitEnd = pattern("""\.git/?$""")
    private val gitLooks = ("status log diff show blame reflog rev-parse rev-list ls-files ls-remote describe shortlog grep").split(' ').toSet()
    private val looksBack = Act(ActKind.READ, "看改动的记录")
    private fun applies(patch: String) = Act(ActKind.WRITE, beside("应用", if (patch.isEmpty()) "一个补丁" else these(listOf(patch), "个补丁")))
    /** git, behind the options of its own. */
    private fun gits(words: List<String>): Act {
        val verb = words.firstOrNull().orEmpty()
        val rest = words.drop(1)
        val said = sift(rest, gitTakes)
        val names = said.names
        val first = names.getOrElse(0) { "" }
        val second = names.getOrElse(1) { "" }
        val to = branch(first)
        fun undone(paths: List<String>) = Act(ActKind.DROP, if (paths.isEmpty() || paths.any { it in setOf(".", ":/", "*") }) "丢掉所有还没提交的改动" else beside("丢掉", things(paths), "里没提交的改动"), true)
        return when (verb) {
            "push" -> {
                val goal = branch(second.removePrefix("+").substringAfterLast(':').swap(refs, ""))
                val there = if (goal.isEmpty()) "" else "$goal 分支"
                if (said.has("delete", "d") || second.startsWith(':')) Act(ActKind.DROP, beside("删掉远端的", there.ifEmpty { "一个分支" }), true)
                else if (said.has("f", "force", "force-with-lease", "mirror", "prune") || second.startsWith('+')) Act(ActKind.PUSH, beside("强行推送，盖掉远端的", there.ifEmpty { "内容" }), true)
                else Act(ActKind.PUSH, beside("把改动推送到", there.ifEmpty { "远端" }))
            }
            "add" -> Act(ActKind.READ, "备好要提交的改动")
            "commit" -> Act(ActKind.SAVE, if (said.has("amend")) "改写上一次提交" else "提交这次的改动")
            "reset" -> if (!said.has("hard", "merge", "keep")) Act(ActKind.SAVE, "撤回一次提交，改动留着") else if (first.isEmpty() || first == "HEAD") undone(emptyList()) else Act(ActKind.DROP, "退回另一个版本，丢掉现在的改动", true)
            "clean" -> if (said.has("n", "dry-run")) looksBack else Act(ActKind.DROP, "删掉没提交过的新文件", true)
            "checkout", "switch" -> {
                val made = said.valueOf("b", "B", "c", "C")
                val at = rest.indexOf("--")
                val files = if (at < 0) names.filter { it == "." || isFile(it) } else rest.drop(at + 1)
                if (made != null) Act(ActKind.SAVE, beside("新建", branch(made), if (branch(made).isEmpty()) "一个分支" else "这个分支"))
                else if (files.isNotEmpty()) undone(files) else if (said.has("f", "force", "discard-changes")) undone(emptyList())
                else Act(ActKind.PULL, beside("切到", if (to.isEmpty()) "另一个版本" else "$to 分支"))
            }
            "restore" -> if (said.has("staged", "S") && !said.has("worktree", "W")) Act(ActKind.SAVE, "撤回备好要提交的改动") else undone(names)
            "stash" -> when (first) {
                "list", "show" -> looksBack
                "drop", "clear" -> Act(ActKind.DROP, "丢掉先前收起来的改动", true)
                "pop", "apply" -> Act(ActKind.SAVE, "把先前收起来的改动放回来")
                else -> Act(ActKind.SAVE, "把还没提交的改动先收起来")
            }
            "branch", "tag" -> {
                val what = if (verb == "tag") "版本标签" else "分支"
                val one = if (to.isEmpty()) "一个$what" else "$to 这个$what"
                if (said.has("d", "D", "delete")) Act(ActKind.DROP, beside("删掉", one), true)
                else if (first.isNotEmpty() && !said.has("l", "list", "contains")) Act(ActKind.SAVE, beside("新建", one)) else looksBack
            }
            "pull", "fetch" -> Act(ActKind.PULL, "把远端的改动拉下来")
            "merge" -> Act(ActKind.PULL, beside("把", to.ifEmpty { "另一个" }, "分支合进来"))
            "rebase" -> Act(ActKind.SAVE, beside("把改动接到", to.ifEmpty { "另一个" }, "分支后面"))
            "revert" -> Act(ActKind.SAVE, "撤销先前的一次提交")
            "filter-branch", "filter-repo" -> Act(ActKind.SAVE, "改写以前所有的提交", true)
            "apply", "am" -> applies(first)
            "clone" -> named(first.swap(gitEnd, "")).let { project -> Act(ActKind.LINK, beside("从", hostOf(first).ifEmpty { "网上" }, "下载", project, if (project.isEmpty()) "一个项目" else "这个项目"), at = otherOf(first)) }
            "config", "remote", "submodule" -> if (names.size < 2) looksBack else Act(ActKind.WRITE, "改 git 的设置")
            else -> if (verb in gitLooks) looksBack else Act(ActKind.RUN, "", danger.containsMatchIn(words.joinToString(" ")))
        }
    }

    private class Service(verbs: String, val deed: ActKind, val does: String) { val verbs = pattern(verbs) }
    private val services = listOf(Service("restart|reload|kickstart", ActKind.RESTART, "重启"), Service("^(?:stop|disable|mask|unload|bootout|delete)$", ActKind.STOP, "停掉"), Service("^(?:start|enable|unmask|load|bootstrap)$", ActKind.START, "启动"))
    private val serviceTakes = pattern("[Hn]")
    private val aDomain = pattern("""(?:gui|user)/\d+""")
    private val serviceEnd = pattern("""\.(?:service|plist)$""")
    /** systemctl restart nginx, service nginx restart, brew services stop redis. */
    private fun serves(words: List<String>): Act {
        val names = sift(words, serviceTakes).names
        val found = services.find { service -> names.any(service.verbs::containsMatchIn) } ?: return Act(ActKind.READ, "看服务的情况")
        val called = names.filterNot { found.verbs.containsMatchIn(it) || aDomain.matches(it) }.map { named(it).swap(serviceEnd, "") }
        val name = called.getOrElse(0) { "" }
        return Act(found.deed, if (name == "all" || called.getOrElse(1) { "" }.isNotEmpty()) "${found.does}几个服务" else if (name.isEmpty()) "${found.does}一个服务" else beside(found.does, name, "这个服务"))
    }

    private val forTheComputer = "brew apt apt-get yum dnf apk pipx".split(' ').toSet()
    private val installers = pattern("""npm|pnpm|yarn|bun|pip\d?|pipx|uv|poetry|gem|cargo|brew|apt|apt-get|yum|dnf|apk""")
    private val installTakes = pattern("[rctCw]|requirement|target|prefix|registry|index-url|filter|group")
    private val aPackage = pattern("""^@?[\w.-]+(?:/[\w.-]+)?""")
    /** npm install lodash, pip install -r requirements.txt, brew upgrade; null for what else these programs do. */
    private fun installs(name: String, words: List<String>): Act? {
        val verb = words.firstOrNull().orEmpty()
        val said = sift(words.drop(1), installTakes)
        val names = said.names
        val forAll = name in forTheComputer || said.has("g", "global")
        val source = names.find { "://" in it }
        val called = names.map { aPackage.find(it)?.value.orEmpty() }
        val many = Words.howMany(called.size, "样东西")
        val what = if (called.any(String::isEmpty)) many else if (called.size < 4) Words.inARow(called) else "${called.take(2).joinToString("、")} 等$many"
        return when {
            verb in setOf("install", "i", "add", "ci", "sync") || name == "yarn" && verb.isEmpty() ->
                if (source != null) Act(ActKind.INSTALL, beside("从", placeOf(source.removePrefix("git+")), "安装一样东西"), true)
                else if (names.isNotEmpty() && names[0] != ".") Act(ActKind.INSTALL, beside(if (forAll) "在这台电脑上安装" else "安装", what))
                else if (forAll) null else Act(ActKind.INSTALL, "装好这个项目要用的东西")
            verb in setOf("uninstall", "remove", "rm", "purge", "autoremove") -> Act(ActKind.DROP, beside("卸载", what.ifEmpty { "用不着的东西" }), forAll)
            verb in setOf("update", "upgrade", "up") -> Act(ActKind.INSTALL, beside("更新", what.ifEmpty { if (forAll) "这台电脑上的软件" else "这个项目要用的东西" }))
            verb in setOf("list", "ls", "outdated", "audit", "view", "info", "show", "search", "why", "freeze") -> Act(ActKind.READ, "看装了哪些东西")
            else -> null
        }
    }

    // Commands and statements that say themselves what they do

    /** NPM and TABLE stand for what comes again and again; $1 is a name out of the command. */
    private class Rule(source: String, val deed: ActKind, val does: String, val isGrave: Boolean = false) {
        val signs = pattern("^(?:" + source.replace("NPM", "(?:npm|pnpm|yarn|bun|make|just)(?: run)?")
            .replace("TABLE", """(?:if (?:not )?exists )?(?:["`\[]?\w+["`\]]?\.)?["`\[]?([\p{L}_][\p{L}\p{N}_-]*)""") + ")", RegexOption.IGNORE_CASE)
    }
    private val commands = listOf(
        Rule("mkfs|newfs|wipefs|fdisk|diskutil (?:erase|partition|reformat)", ActKind.DROP, "格式化一块磁盘", true),
        Rule("(?:reboot|systemctl reboot|shutdown .*-r) ", ActKind.RESTART, "重启这台电脑", true),
        Rule("(?:shutdown|poweroff|halt|systemctl (?:poweroff|halt|suspend)) ", ActKind.STOP, "关掉这台电脑", true),
        Rule("(?:defaults write|networksetup|systemsetup|pmset|sysctl|ufw|iptables|csrutil|passwd|useradd|usermod) ", ActKind.WRITE, "改这台电脑的设置", true),
        Rule("security ", ActKind.READ, "看钥匙串里的密码", true),
        Rule("crontab .*-r ", ActKind.DROP, "删掉所有定时要做的事", true),
        Rule("crontab .*-l ", ActKind.READ, "看定时要做的事"),
        Rule("crontab ", ActKind.WRITE, "改定时要做的事", true),
        Rule("(?:mail|mailx|sendmail|mutt) ", ActKind.SEND, "发一封邮件", true),
        Rule("""(?:NPM|cargo|poetry|uv|twine|gem) (?:publish|deploy|release|upload)(?::\S+)? """, ActKind.SEND, "把这个项目发布出去", true),
        Rule("docker(?: compose|-compose) down .*(?:-v|--volumes) ", ActKind.DROP, "停掉这个项目，连它的数据一起删掉", true),
        Rule("docker(?: compose|-compose) (?:down|stop) ", ActKind.STOP, "停掉这个项目"),
        Rule("""docker(?: compose|-compose) up |(?:vite|nodemon|uvicorn|gunicorn|http-server|serve) |(?:next|astro) (?:dev|start) |(?:flask|cargo|flutter) run """ +
            """|python\S* -m (?:http\.server|flask|uvicorn) |NPM (?:start|dev|serve|preview)(?::\S+)? """, ActKind.START, "启动这个项目"),
        Rule("""(?:\S+ )+--(?:fix|write) |(?:black|isort|gofmt|rustfmt|prettier) |(?:cargo|go|ruff) (?:fmt|format) |NPM (?:format|fmt) """, ActKind.WRITE, "整理代码的格式"),
        Rule("""(?:pytest|jest|vitest|mocha|rspec|phpunit|ctest|tox) |python\S* -m (?:pytest|unittest) |node (?:\S+ )*--test |(?:NPM|go|cargo|swift|deno|dotnet|mvn|gradlew?|xcodebuild|playwright)""" +
            """(?: -\S+)* (?:\w+:)*(?:tests?|t|check|test\w*UnitTest|e2e|unit)(?::\S+)? """, ActKind.CHECK, "跑一遍测试"),
        Rule("""(?:eslint|ruff|flake8|pylint|mypy|pyright|shellcheck) |tsc (?:\S+ )*--noEmit |cargo clippy |NPM (?:lint|typecheck|type-check)(?::\S+)? """, ActKind.CHECK, "检查一遍代码"),
        Rule("""(?:tsc|webpack|rollup|esbuild|cmake|ninja|xcodebuild) |make (?:-\S+ )*$|(?:NPM|vite|next|cargo|go|swift|mvn|gradlew?|docker|docker compose|dotnet)""" +
            """(?: -\S+)* (?:\w+:)*(?:build|package|assemble\w*|compile\w*|bundle\w*|all)(?::\S+)? """, ActKind.CHECK, "构建这个项目"),
        Rule("""(?:NPM|gradlew?) ([A-Za-z][\w:.-]*) """, ActKind.RUN, "运行 $1 这个脚本"),
        Rule("""python\S* -m venv (?:\S+ )*?(\S+) $""", ActKind.WRITE, "新建 $1 这个运行环境"),
        Rule("""(?:unzip|gunzip|tar (?:-\S*x|x)\S*) """, ActKind.WRITE, "解开一个压缩包"),
        Rule("""(?:zip|gzip|tar (?:-\S*c|c)\S*) """, ActKind.WRITE, "把文件打成一个压缩包"),
        Rule("(?:ps|top|uname|whoami|id|hostname|date|uptime|printenv|free|df|du|sw_vers|lsof|netstat|ifconfig|journalctl|which|defaults read|docker (?:ps|images|logs|inspect)) ", ActKind.READ, "看电脑的情况"),
        Rule("(?:ls|tree|eza) ", ActKind.READ, "看文件夹里有什么"),
        Rule("(?:find|fd|locate|mdfind) ", ActKind.READ, "找文件"),
    )
    private val statements = listOf(
        Rule("drop table TABLE", ActKind.DROP, "删掉 $1 这张表", true), Rule("drop (?:database|schema) TABLE", ActKind.DROP, "删掉 $1 这个数据库", true), Rule("drop ", ActKind.DROP, "删掉数据库里的一样东西", true),
        Rule("truncate (?:table )?TABLE", ActKind.DROP, "清空 $1 这张表", true),
        Rule("""delete from TABLE .*\bwhere\b""", ActKind.DROP, "删掉 $1 这张表里的一些记录", true), Rule("delete from TABLE", ActKind.DROP, "删掉 $1 这张表里的所有记录", true),
        Rule("""update TABLE .*\bwhere\b""", ActKind.WRITE, "改 $1 这张表里的一些记录", true), Rule("update TABLE", ActKind.WRITE, "改 $1 这张表里的所有记录", true),
        Rule("alter table TABLE", ActKind.WRITE, "改 $1 这张表的样子", true), Rule("""(?:insert|replace) (?:or \w+ )?into TABLE""", ActKind.WRITE, "往 $1 这张表里加记录"), Rule("""create (?:\w+ )*?table TABLE""", ActKind.WRITE, "新建 $1 这张表"),
        Rule("(?:grant|revoke|(?:create|alter) (?:user|role)) ", ActKind.ALLOW, "改数据库的权限", true),
        Rule("""(?:select|with) (?!.*\b(?:delete|update|insert|drop)\b).*?\bfrom TABLE""", ActKind.READ, "查 $1 这张表"), Rule("""(?:select|show|describe|explain|pragma|\\d|\.tables|\.schema)""", ActKind.READ, "查一查数据库"),
    )
    private fun told(line: String, rules: List<Rule>): Act? {
        if (line.length > LONGEST_LINE) return hidden
        for (rule in rules) {
            val found = rule.signs.find(line) ?: continue
            val name = named(found.groupValues.getOrElse(1) { "" }).trim()
            val does = if (name.isEmpty()) rule.does.replace(" $1 这", "一") else if (name.startsWith('「')) rule.does.replace(" $1 ", name) else rule.does.replace("$1", name)
            return Act(rule.deed, does, rule.isGrave)
        }
        return null
    }
    private val remarks = pattern("""--[^\n]*|/\*[\s\S]*?\*/""")
    private val texts = pattern("'[^']*'")
    private val gaps = pattern("""\s+""")
    private val around = pattern("^(?: |begin |commit |set |use |end )", RegexOption.IGNORE_CASE)
    fun queries(sql: String): List<Act> = sql.swap(remarks, " ").swap(texts, "''").split(';').map { "${it.swap(gaps, " ").trim()} " }.filterNot(around::containsMatchIn).map { told(it, statements) ?: hidden }

    // Programs

    /** Programs that only run another one: which of their options have a value, and how many words of their own stand before it. */
    private val wraps = mapOf(
        "sudo" to ("[ugpCDRTh]|user|group|prompt|chdir" to 0), "doas" to ("[uC]" to 0), "env" to ("[uC]|unset|chdir" to 0), "nohup" to ("" to 0), "command" to ("" to 0), "exec" to ("a" to 0), "time" to ("[fo]" to 0),
        "nice" to ("n|adjustment" to 0), "timeout" to ("[ks]|signal|kill-after" to 1), "xargs" to ("[nIPLdsEa]|max-args|max-procs|delimiter" to 0), "npx" to ("p|package" to 0),
        "npm exec" to ("" to 1), "pnpm exec" to ("" to 1), "bundle exec" to ("" to 1), "poetry run" to ("" to 1), "uv run" to ("with|python" to 1),
    ).mapValues { (_, how) -> pattern(how.first) to how.second }
    /** What stands around a command, and what does nothing that is worth a word. */
    private val syntax = pattern("""^(?:if|then|elif|else|while|until|do|function|[!{}])$|^\w+=""")
    private val quiet = "cd echo printf true false : test [ [[ export unset set local shift return exit break continue sleep wait read fi done esac for case type seq basename dirname tr tee pbcopy".split(' ').toSet()
    private val shells = setOf("sh", "bash", "zsh", "dash", "ksh", "fish")
    private val runners = pattern("""python[\d.]*|node|deno|bun|tsx|ts-node|ruby|perl|php|osascript|java|swift|go""")
    /** Programs that show files, and those whose first word says what to look for. */
    private val shows = "cat less more head tail wc file stat strings diff cmp sort uniq cut md5 shasum sha256sum".split(' ').toSet()
    private val sifts = setOf("grep", "rg", "awk", "sed", "jq", "perl")
    /** What is dangerous by its words alone, whatever the program is. */
    private val danger = pattern("""\b(?:su|rm|rmi|rmdir|unlink|shred|dd|mkfs|delete|destroy|terminate|truncate|purge|prune|drop\w*|erase|wipe|flush\w*|clean|publish|deploy|uninstall|reset|revoke|""" +
        """p?kill(?:all)?|shutdown|reboot|poweroff|halt)\b|(?:^| )--?(?:force|hard|no-preserve-root)\b|\bbranch\s-D\b""", RegexOption.IGNORE_CASE)

    fun isDangerous(text: String) = danger.containsMatchIn(text)
    private fun programOf(word: String?) = word.orEmpty().substringAfterLast('/').lowercase()
    private fun isLoading(words: List<String>) = programOf(words.firstOrNull()) in setOf("curl", "wget")
    private val runsItsWords = pattern("-[a-z]*c")
    /** Whether a shell runs what comes through the pipe, without anybody having seen it. */
    private fun isTrusting(step: Step?) = step != null && step.isPiped && programOf(step.words.find { it != "sudo" && it != "env" && !it.startsWith('-') }) in shells && step.words.none(runsItsWords::matches)
    /** What echo hands on, word for word. */
    private fun printed(step: Step?) = if (step != null && programOf(step.words.firstOrNull()) in setOf("echo", "printf")) step.words.drop(1).joinToString(" ") else ""
    private val blindly = Act(ActKind.RUN, "直接运行一段看不见内容的脚本", true)
    private fun isSeen(file: String) = UNSEEN !in file || named(file).isNotEmpty()
    /** [line] is all that is said to it. */
    private fun aScript(file: String, line: String) = if (isSeen(file)) Act(ActKind.RUN, beside("运行", these(listOf(file), if (isFile(file)) "个脚本" else "个程序")), danger.containsMatchIn(line)) else blindly
    fun elsewhere(place: String, acts: List<Act>, other: String = "") = acts.map { Act(it.deed, if (it.does.isEmpty()) "" else beside(place, it.does), it.isGrave, other.ifEmpty { it.at }) }
    /** What a script does; where nothing is worth a word it still does something. */
    fun does(script: String, here: Here): List<Act> = scriptDoes(script, here).ifEmpty { listOf(unclear) }

    private val nowhere = pattern("""/dev/(?:null|std\w+|tty)""")
    /** One command of a script. [from] is the one it gets its words from through a pipe. */
    private fun commandDoes(given: List<String>, step: Step, from: Step?, here: Here, into: List<String> = step.into): List<Act> {
        var words = given
        var isRoot = false
        while (true) {
            while (words.isNotEmpty() && syntax.containsMatchIn(words[0])) words = words.drop(if (words[0] == "function") 2 else 1)
            val name = programOf(words.firstOrNull())
            val (takes, own) = wraps[name] ?: wraps["$name ${words.getOrNull(1)}"] ?: break
            isRoot = isRoot || name == "sudo" || name == "doas"
            words = behind(words, takes, own) + if (name == "xargs") listOf(UNSEEN) else emptyList()
        }
        val name = programOf(words.firstOrNull())
        var acts = if (words.isEmpty()) emptyList() else programDoes(name, words, step, from, here)
        val files = (into + if (name == "tee") sift(words.drop(1)).names else emptyList()).filterNot(nowhere::matches)
        val onlyShows = acts.all { it.deed == ActKind.READ }
        if (files.isNotEmpty() && name in setOf("", ":", "true")) acts = acts + Act(ActKind.DROP, beside("清空", these(files)), true)
        else if (files.isNotEmpty() && !isLoading(given) && (onlyShows || files.any { isFar(it, here) })) acts = listOf(writes(files, here)) + if (onlyShows) emptyList() else acts
        return if (!isRoot) acts else elsewhere("用管理员权限", acts.ifEmpty { listOf(unclear) }).map { Act(it.deed, it.does.ifEmpty { "用管理员权限运行一条命令" }, true, it.at) }
    }

    private val shellTakes = pattern("[oO]")
    private val someText = pattern("-[a-z]*c", RegexOption.IGNORE_CASE)
    private val setsUp = pattern("""activate$|\.env$|rc$|profile$|nvm\.sh$""")
    private val sshTakes = pattern("[bcDEeFIiJLlmOopQRSWw]")
    private val copyTakes = pattern("[eiPFJlo]|exclude|include|rsh|port")
    private val away = pattern("""^(?:[\w.-]+@)?[\w.-]{2,}:(?!//)""")
    private val beforeColon = pattern("^[^:]*:")
    private val mayRun = pattern("[ugoa]*\\+x")
    private val aPort = pattern("""\blsof\b.*?:(\d{2,5})\b""")
    private val aProgram = pattern("""[\w.-]{2,40}""")
    private val dataTakes = pattern("[cefhpUud]|command|execute|file|host|port|user|username|dbname")
    private val runsMore = pattern("^(?:awk|perl) .*(?:system|exec|unlink)")
    private val inPlace = pattern("^-[a-z]*i|^--in-place")
    private val aProject = pattern("""^python\S* -m pip """)
    private val scriptEnd = pattern("""\.(?:sh|py|js|ts|rb|command)$""")
    private val codeFollows = pattern("-(?:c|e|p|r|-eval)")
    private val moveTakes = pattern("t|target-directory")
    private val modeTakes = pattern("m")
    private val touchTakes = pattern("[tdr]")
    private val patchTakes = pattern("i|input")
    private val showTakes = pattern("[nckdft]")
    private val siftTakes = pattern("[efmABCF]")
    private val runTakes = pattern("[mWX]|cp|require|loader")

    private fun programDoes(name: String, words: List<String>, step: Step, from: Step?, here: Here): List<Act> {
        val rest = words.drop(1)
        val line = (listOf(name) + rest).joinToString(" ", postfix = " ") { it.swap(gaps, "\u00a0") }
        val heard = step.fed.ifEmpty { printed(from) }
        if (name in shells) {
            val at = rest.indexOfFirst(someText::matches)
            val said = sift(rest, shellTakes)
            val file = if (said.has("s")) "" else said.names.firstOrNull().orEmpty().ifEmpty { step.out }
            if (at < 0 && file.isNotEmpty() && isSeen(file)) return listOf(aScript(file, line))
            val text = if (at < 0) heard else rest.getOrElse(at + 1) { "" }
            if (text.isNotEmpty() && text != UNSEEN) return does(text, here)
            val source = (listOfNotNull(from) + step.inside.flatMap(::stepsOf)).map(Step::words).firstOrNull(::isLoading)?.find(::isAddress)
            return listOf(if (source == null) blindly else Act(ActKind.RUN, beside("从", placeOf(source), "下载一段脚本，直接运行"), true))
        }
        if (name == "eval") return listOf(blindly)
        if (UNSEEN in name) return listOf(hidden)
        if (name in quiet) return emptyList()
        known(name, words, line, heard, step, from, here)?.let { return it }
        if (name in shows) return sift(rest, showTakes).names.let { if (it.isEmpty()) emptyList() else listOf(reads(it, here)) }
        // awk and perl can run whatever they like
        if (name in sifts && !runsMore.containsMatchIn(line)) {
            val said = sift(rest, siftTakes)
            val paths = said.names.drop(if (said.has("e", "f")) 0 else 1)
            if (name == "grep" || name == "rg") return if (from != null) emptyList() else listOf(Act(ActKind.READ, beside("在", paths.singleOrNull()?.let(::named).orEmpty().ifEmpty { "文件" }, "里找东西")))
            if ((name == "sed" || name == "perl") && rest.any(inPlace::containsMatchIn)) return listOf(writes(paths, here))
            if (name != "perl") return if (paths.isEmpty()) emptyList() else listOf(reads(paths, here))
        }
        val isOut = rest.any { isAbsolute(it) && isFar(it, here) }
        fun isGrave() = danger.containsMatchIn(line + heard)
        val installed = if (aProject.containsMatchIn(line)) installs("pip", rest.drop(2)) else if (installers.matches(name)) installs(name, rest) else null
        (installed ?: told(line, commands))?.let { return listOf(if (it.deed == ActKind.WRITE && isOut || it.deed == ActKind.RUN && isGrave()) Act(it.deed, it.does, true) else it) }
        if (name == "systemctl") return listOf(serves(rest))
        if (words[0].any { it == '/' || it == '\\' } || scriptEnd.containsMatchIn(name)) return listOf(aScript(words[0], line))
        if (!runners.matches(name)) return listOf(Act(ActKind.RUN, "", name in sifts || isOut || isGrave()))
        val file = sift(rest, runTakes).names.find { it != "run" } ?: step.out.ifEmpty { null }
        if (step.fed.isNotEmpty() || rest.any(codeFollows::matches) || from != null && file == null) return listOf(Act(ActKind.RUN, "运行一段代码", true))
        return listOf(file?.let { aScript(it, line) } ?: unclear)
    }

    /** Programs with words of their own; null for all the others. */
    private fun known(name: String, words: List<String>, line: String, heard: String, step: Step, from: Step?, here: Here): List<Act>? {
        val rest = words.drop(1)
        val first = rest.firstOrNull().orEmpty()
        val last = rest.lastOrNull().orEmpty()
        return when (name) {
            "source", "." -> if (setsUp.containsMatchIn(first)) return emptyList() else if (first.startsWith("/dev/")) blindly else aScript(first, line)
            "trap" -> return if (first.isEmpty() || first == "-") emptyList() else scriptDoes(first, here)
            "alias" -> return rest.flatMap { scriptDoes(it.substringAfter('=', ""), here) }
            "ssh" -> {
                val said = behind(words, sshTakes)
                val host = said.firstOrNull().orEmpty()
                val place = hostOf(host).ifEmpty { "另一台电脑" }
                val text = said.drop(1).joinToString(" ").ifEmpty { heard }
                return if (text.isEmpty()) listOf(Act(ActKind.LINK, beside("连到", place), at = otherOf(host))) else elsewhere("在 $place 上", does(text, here.copy(cwd = "", roots = emptyList())), otherOf(host))
            }
            "find" -> {
                val at = rest.indexOfFirst { it in setOf("-exec", "-execdir", "-ok") }
                if ("-delete" in rest) drops(listOf("*?")) else if (at < 0) null
                else return commandDoes(rest.drop(at + 1).filterNot { it == ";" || it == "+" }.map { it.replace("{}", UNSEEN) }, step, null, here, into = emptyList())
            }
            "rm", "unlink", "rmdir", "rimraf", "shred" -> sift(rest).let { drops(it.names, name == "rmdir" || name == "rimraf" || it.has("r", "R", "recursive")) }
            "mv", "cp" -> {
                val said = sift(rest, moveTakes)
                val to = said.valueOf("t", "target-directory")
                moves(if (name == "mv") "移到" else "复制到", if (to == null) said.names.dropLast(1) else said.names, to ?: said.names.lastOrNull().orEmpty(), here)
            }
            "scp", "rsync" -> {
                val said = sift(rest, copyTakes)
                val names = said.names.dropLast(1)
                val to = said.names.lastOrNull().orEmpty()
                val source = names.find(away::containsMatchIn)
                val what = things(names.map { it.swap(beforeColon, "") })
                val isMirror = said.has("delete")
                val extra = if (isMirror) "，那边多出来的会删掉" else ""
                if (away.containsMatchIn(to)) Act(ActKind.SEND, beside("把", what, "传到", hostOf(to)) + extra, isMirror, otherOf(to))
                else if (source != null) Act(ActKind.LINK, beside("从", hostOf(source), "下载", what) + extra, isMirror || isFar(to, here), otherOf(source))
                else Act(ActKind.MOVE, beside("把", what, "复制到", named(to).ifEmpty { "另一个地方" }) + extra, isMirror || isFar(to, here))
            }
            "mkdir" -> writes(sift(rest, modeTakes).names, here, "新建", "个文件夹")
            "touch" -> writes(sift(rest, touchTakes).names, here, "新建")
            "chmod", "chown" -> {
                val said = sift(rest)
                val paths = said.names.drop(1)
                val isAll = said.has("R", "recursive")
                val isGrave = isAll || paths.any { isFar(it, here) }
                if (name == "chmod" && !isAll && mayRun.matches(said.names.firstOrNull().orEmpty())) Act(ActKind.ALLOW, beside("让", things(paths), "可以运行"), isGrave)
                else Act(ActKind.ALLOW, beside("改", things(paths), if (isAll) "里所有东西的" else "的", if (name == "chmod") "权限" else "主人"), isGrave)
            }
            "kill", "pkill", "killall" -> {
                val port = aPort.find(step.inside.joinToString(","))?.groupValues?.get(1)
                val who = sift(rest).names.firstOrNull().orEmpty()
                val which = if (port != null) "占着 $port 端口的" else if (name == "kill") (if (who.isNotEmpty() && who.all { it in '0'..'9' }) "一个正在跑的" else null) else if (aProgram.matches(who)) "所有叫 $who 的" else null
                Act(ActKind.STOP, "结束${which ?: "一些正在跑的"}程序", true)
            }
            "dd" -> Act(ActKind.DROP, if ("of=/dev/" in line) "往一块磁盘上直接写数据" else "", true)
            "curl", "wget" -> fetches(name == "wget", rest, step, here)
            "git" -> gits(behind(words, gitTakesItself))
            "patch", "apply_patch" -> {
                val text = if (name == "patch") heard else first.ifEmpty { heard }
                if (text.isNotEmpty()) return patchDoes(text, here)
                applies(step.out.ifEmpty { sift(rest, patchTakes).valueOf("i", "input").orEmpty() })
            }
            "open" -> Act(ActKind.START, beside("打开", if (isAddress(last)) hostOf(last) else named(last).ifEmpty { "一样东西" }))
            "psql", "mysql", "sqlite3" -> {
                val said = sift(rest, dataTakes)
                val file = said.valueOf("f", "file") ?: step.out
                val sql = said.valueOf("c", "command", "e", "execute") ?: said.names.find { gaps.containsMatchIn(it) } ?: heard
                if (file.isNotEmpty()) Act(ActKind.RUN, beside("在数据库里运行", these(listOf(file))), true) else if (sql.isNotEmpty()) return queries(sql) else if (from != null) blindly else Act(ActKind.LINK, "连到数据库")
            }
            "service", "launchctl", "pm2" -> serves(rest)
            "brew" -> if (first == "services") serves(rest.drop(1)) else null
            else -> null
        }?.let(::listOf)
    }

    /** Everything in a script that is worth a word. */
    fun scriptDoes(script: String, here: Here): List<Act> {
        if (here.depth > 4 || script.length > LONGEST) return listOf(hidden)
        var now = here.copy(depth = here.depth + 1)
        val steps = stepsOf(script)
        return steps.flatMapIndexed { at, step ->
            if (step.words.firstOrNull() == "cd") now = now.copy(cwd = placed(now.cwd, step.words.getOrElse(1) { "~" }))
            if (isTrusting(steps.getOrNull(at + 1))) return@flatMapIndexed emptyList()
            val inside = if (programOf(step.words.firstOrNull()) in shells) emptyList() else step.inside.flatMap { scriptDoes(it, now) }.filter { it.deed != ActKind.READ }
            inside + commandDoes(step.words, step, if (step.isPiped) steps.getOrNull(at - 1) else null, now)
        }
    }

    private fun patched(how: String) = pattern("""^\*\*\* $how File: (.+)$""", RegexOption.MULTILINE)
    private val adds = patched("Add")
    private val deletes = patched("Delete")
    private val updates = patched("Update")
    private val compared = pattern("""^--- (?:a/)?(\S+).*\r?\n\+\+\+ (?:b/)?(\S+)""", RegexOption.MULTILINE)
    /** A patch says itself which files it touches. */
    fun patchDoes(patch: String, here: Here): List<Act> {
        val (made, gone, changed) = listOf(adds, deletes, updates).map { how -> how.findAll(patch).map { it.groupValues[1].trim() }.toMutableList() }
        for (file in compared.findAll(patch)) {
            val (from, to) = file.destructured
            if (to == "/dev/null") gone += from else (if (from == "/dev/null") made else changed) += to
        }
        return listOfNotNull(changed.ifEmpty { null }?.let { writes(it, here) }, made.ifEmpty { null }?.let { writes(it, here, "新建") }, gone.ifEmpty { null }?.let { drops(it) })
    }

    private fun inTurn(all: List<String>) = if (all.size > 1) "${all.dropLast(1).joinToString("，")}，再${all.last()}" else all.firstOrNull().orEmpty()
    /** Several deeds in one sentence, '' when that would be too much for one. What cannot be undone is never left out. */
    fun together(acts: List<Act>): Pair<String, Boolean> {
        val each = (acts + acts.filter { it.isGrave }).associateBy { it.does }.values
        val isFetched = each.any { it.deed == ActKind.LINK && "下载" in it.does }
        val isGrave = each.any { it.isGrave || isFetched && it.deed == ActKind.RUN }
        // Looking around is not worth a word beside what comes of it.
        val real = each.filter { it.deed != ActKind.READ || it.isGrave || OUTSIDE in it.does }
        val all = real.ifEmpty { each.toList() }
        val says = inTurn(all.map { it.does })
        if (all.size < 2 || all.size < 4 && all.all { it.does.isNotEmpty() } && says.length <= 40) return says to isGrave
        return (all.find { it.isGrave && it.does.isNotEmpty() }?.let { "${it.does}，还要做别的事" } ?: if (real.isEmpty()) "看一些文件" else "") to isGrave
    }
}

/** A request as it comes from the host. [plain] and [means] are its own words for people. */
internal class Request(val tool: String? = null, val summary: String? = null, val detail: String? = null, val plain: String? = null, val means: String? = null)
internal class RequestWords(
    /** Read after 想: 删掉 data 这个文件夹 */
    val does: String,
    /** The consequence, where somebody wrote one. */
    val then: String?,
    /** Word for word, everything the title does not say. */
    val command: String?,
    /** It has to be seen from the beginning: the title is general or only what the helper claims, or it cannot be undone. */
    val isOpen: Boolean,
    /** The title can only say what sort of thing it is. */
    val isGeneral: Boolean,
    /** It has to be asked every time and never goes for a whole task. */
    val isForOnce: Boolean,
)

/** What one is asked to say yes to. */
internal object Requests {
    /** The labels a host puts before the parts of a request, and the names tools give them. */
    private enum class Field(names: String) {
        COMMAND("(?:(?:要|将|即将)?(?:执行|运行)(?:的?命令|的?脚本)?|命令行?|脚本|command(?: ?line)?|cmd|run|shell|script)"),
        CWD("(?:(?:工作|当前|所在)?(?:目录|文件夹)|(?:working ?)?dir(?:ectory)?|work ?dir|cwd|dir ?path|folder(?: ?path)?)"),
        TARGET("(?:目标(?:文件|路径|位置)?|文件(?:路径|名)?|路径|位置|写入|保存(?:到|位置|路径)|另存为|输出(?:到|文件|路径)|(?:output|save) ?(?:file|path|to|as)|(?:target ?|absolute ?|notebook ?|old ?)?(?:file|path)(?: ?path| ?name)?|target|source)"),
        TO("(?:新位置|移到|目的地|新名字|dest(?:ination)?|new ?(?:path|name))"),
        URL("(?:(?:请求|目标)?(?:地址|网址|链接|接口)|域名|url|uri|link|endpoint)"),
        HOST("(?:(?:目标|远程)?主机|服务器|host(?: ?name)?|server)"),
        METHOD("(?:(?:请求)?方法|method)"),
        WHO("(?:收件人|收信人|发给|to|recipients?|to ?email)"),
        SQL("(?:语句|sql|query|statement)"),
        THEN("(?:影响|后果|风险|impact|effect)"),
        ARGS("(?:参数|输入|arg(?:ument)?s|input|param(?:eter)?s)"),
        TOOL("(?:工具|tool(?: ?name)?)"),
        BODY("(?:(?:新|旧)?内容|正文|请求体|数据|改动|补丁|差异|body|contents?|data|payload|diff|patch|text|message|new ?str(?:ing)?|code ?content)"),
        WHY("(?:reason|why|description|explanation|justification|purpose|notes?|risk|timeout)");
        private val names = pattern(names, RegexOption.IGNORE_CASE)

        companion object {
            private val nextWord = pattern("([a-z])([A-Z])")
            fun of(label: String): Field? = label.swap(nextWord, "$1 $2").replace('_', ' ').replace('-', ' ').trim().let { said -> if (said.isEmpty()) null else entries.find { it.names.matches(said) } }
        }
    }

    private val key = pattern(""""(\w+)"\s*:\s*""")
    private fun unescaped(text: String) = if ('\\' !in text) text else runCatching { Json.parseToJsonElement("\"$text\"").jsonPrimitive.content }.getOrDefault(text)
    /** Where the quotation ends that begins at [from]; -1 where it was cut off. */
    private fun quotedTo(text: String, from: Int): Int {
        var i = from + 1
        while (i < text.length && text[i] != '"') i += if (text[i] == '\\') 2 else 1
        return if (i < text.length) i else -1
    }
    /** Finds "command": "rm -rf build" in what was given to a tool, also where that was cut off. Words in a list are one command. */
    private fun inJson(text: String, fields: MutableMap<Field, String>) {
        fun put(field: Field?, value: String) {
            val before = fields[field ?: return]
            fields[field] = if (field == Field.COMMAND && !before.isNullOrEmpty()) "$before\n$value" else before ?: value
        }
        var at = 0
        while (true) {
            val found = key.find(text, at) ?: return
            val field = Field.of(found.groupValues[1])
            val from = found.range.last + 1
            var to = -1
            when (text.getOrNull(from)) {
                '"' -> {
                    to = quotedTo(text, from)
                    if (to > 0) put(field, unescaped(text.substring(from + 1, to)))
                }
                '[' -> {
                    val words = mutableListOf<String>()
                    var i = from + 1
                    while (i < text.length) {
                        if (text[i] == ']') { to = i; break }
                        if (text[i] == '"') {
                            val end = quotedTo(text, i)
                            if (end < 0) break
                            words += unescaped(text.substring(i + 1, end))
                            i = end
                        } else if (text[i] != ',' && !text[i].isWhitespace()) break
                        i++
                    }
                    if (words.isEmpty()) to = -1
                    if (to > 0) put(field, words.joinToString(" ") { "'${it.replace("'", "'\\''")}'" })
                }
            }
            at = if (to > 0) to + 1 else found.range.first + 1
        }
    }

    private val poured = pattern("""<<-?\s*["']?(\w+)""")
    /** Whether a command goes on in the next line: a quotation or a poured text is still open. */
    private fun goesOn(command: String): Boolean {
        val end = poured.find(command)?.groupValues?.get(1)
        if (command.endsWith('\\') || end != null && !Regex("^\\s*$end\\s*$", RegexOption.MULTILINE).containsMatchIn(command)) return true
        var quote: Char? = null
        var i = 0
        while (i < command.length) {
            val sign = command[i]
            if (sign == '\\' && quote != '\'') i++ else if (quote == null && (sign == '"' || sign == '\'')) quote = sign else if (sign == quote) quote = null
            i++
        }
        return quote != null
    }

    private class Sorted(val fields: Map<Field, String>, val said: List<String>, val aside: List<String>, val loose: String)
    private const val A_LETTER = "\u3400-\u9fffA-Za-z"
    private val labelled = pattern("""^\s*(?:[-*•]\s*)?([$A_LETTER][$A_LETTER _-]{0,18}?)\s*(?:：|:(?![/\\]))\s*(.*)$""")
    private val inHan = pattern("""^[（(「]?[\u3400-\u9fff]""")
    private val someLabel = pattern("^[^，。]{1,8}：")
    /** What a shell would run even in the middle of a sentence: 没什么; rm a.txt */
    private val runsOn = pattern("""[;&|`]|\$\(""")
    private val lineEnd = pattern("""\r?\n""")
    private val severalTimes = setOf(Field.COMMAND, Field.ARGS, Field.TARGET)
    /** A request, sorted: what stands behind a label, whole lines somebody wrote, and everything else. For a shell a line of its own is never taken for a file. */
    private fun sorted(detail: String, isShell: Boolean): Sorted {
        val fields = mutableMapOf<Field, String>()
        val said = mutableListOf<String>()
        val aside = mutableListOf<String>()
        val loose = mutableListOf<String>()
        var last: Field? = null
        for (line in detail.split(lineEnd)) {
            val (label, value) = labelled.find(line)?.destructured?.toList() ?: listOf("", "")
            val field = Field.of(label)
            val isHan = inHan.containsMatchIn(Words.unsigned(line.trim()))
            val before = last?.let(fields::get).orEmpty()
            val open = last
            if (open != null && (open == Field.BODY || open == Field.COMMAND && (goesOn(before) || field == null && !isHan))) fields[open] = "$before\n$line"
            else if (goesOn(loose.joinToString("\n"))) loose += line
            else if (field != null && !(field == Field.TO && !fields[Field.WHO].isNullOrEmpty())) {
                if (field != Field.COMMAND && runsOn.containsMatchIn(line)) aside += line
                last = field
                fields[field] = if (field in severalTimes && !fields[field].isNullOrEmpty()) "${fields[field]}\n$value" else value
            } else if (isHan) {
                if (runsOn.containsMatchIn(line)) aside += line
                last = null
                if (!someLabel.containsMatchIn(line)) said += line.trim()
            } else if (!isShell && open != null && fields[Field.COMMAND].isNullOrEmpty() && (open == Field.ARGS || open == Field.TARGET && before.isEmpty())) fields[open] = "$before\n$line".trim()
            else loose += line
        }
        return Sorted(fields, said, aside, loose.joinToString("\n").trim())
    }

    private val inWords = listOf(
        Craft.DROP to "^(?:删|移除|清空|delete|remove)", Craft.MOVE to "^(?:移动|挪|重命名|改名|move|rename)", Craft.READ to "^(?:读|查看|阅读|看|打开|read|view|open)",
        Craft.WRITE to "^(?:写|修改|编辑|更新|改|创建|新建|保存|覆盖|write|edit|update|modify|create|save|overwrite)", Craft.NET to "^(?:访问|连接|连到|请求|下载|获取|抓取|向|往|access|connect|fetch|download|request)",
    ).map { (craft, verbs) -> craft to pattern(verbs, RegexOption.IGNORE_CASE) }
    private val somePath = pattern("""(?:~|\.{1,2})?/[^\s，。；、："'`」）)]+|[A-Za-z]:\\[^\s，。；、"'`」）)]+|[\w@.+-]+\.[a-z]\w{0,7}\b(?!\.)""", RegexOption.IGNORE_CASE)
    private val toRun = pattern("""^(?:(?:执行|运行|跑|run|execute)\s*(?:(?:以下|下面的?|这条|一条)?\s*(?:shell\s*)?(?:命令|脚本|command))?|命令|command)\s*[：:]?\s*`?([^`]+?)`?$""", RegexOption.IGNORE_CASE)
    private val aCall = pattern("""([A-Z]\w+)\(([\s\S]*)\)""")
    private val someData = pattern("""^(?:\w+\s*)?[{\[(]\s*["{]""")
    private val isInJson = pattern("""^\s*[{\[]""")
    private val prompt = pattern("""^\s*[$%]\s+""", RegexOption.MULTILINE)
    private val beforeData = pattern("""^(\w+)\s*\{""")
    private val aPatch = pattern("""^\s*(?:\*\*\* (?:Begin Patch|(?:Add|Update|Delete) File: )|diff --git |Index: |--- \S)""")
    private val toldToAnEditor = pattern("""\w+""")
    private val mail = pattern("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
    private val aMail = pattern("mail|邮件", RegexOption.IGNORE_CASE)
    private val betweenWords = pattern("""[\s，。；、「」"'`（）()]+""")
    private val method = pattern("""\b(?:POST|PUT|PATCH|DELETE)\b""")
    private val oneWord = pattern("""\S+""")
    private val onDisk = setOf(Craft.WRITE, Craft.READ, Craft.DROP, Craft.MOVE, Craft.FIND)
    private val aLink = pattern("""(?:[A-Z]{3,7}\s+)?(\S+)""")
    private val someAddress = pattern("""\w+://\S+""")
    private val userAt = pattern("""^[\w.-]+@""")
    private val goesUp = pattern("(?:^|[ _])(?:upload|上传)", RegexOption.IGNORE_CASE)
    private val comesDown = pattern("(?:^|[ _])(?:download|下载)", RegexOption.IGNORE_CASE)
    private val wholePath = pattern("""^(?:~|\.{0,2}/|[A-Za-z]:\\)""")
    private val hanOrGap = pattern("""[\u3400-\u9fff\s]""")
    /** Behind 目标 stands a file, an address, or only what somebody is after: 让读数不再丢. */
    private fun isPath(text: String) = wholePath.containsMatchIn(text) || Commands.isFile(text) || !hanOrGap.containsMatchIn(text)

    private class Found(val acts: List<Act>, val craft: Craft?, val name: String, val known: String?, val said: List<String>, val then: String?)
    /** Everything a request would do. [wish] is how the helper itself calls it. */
    private fun requestDoes(tool: String?, wish: String, detail: String, folder: String): Found = with(Commands) {
        val parts = sorted(detail.take(2 * LONGEST), Craft.of(Craft.inOneCase(tool.orEmpty())) == Craft.RUN)
        val said = parts.said
        val call = aCall.matchEntire(parts.loose)?.destructured
        val given = call?.component2() ?: parts.loose
        val isData = someData.containsMatchIn(given)
        val words = if (isData) "" else given.swap(prompt, "")
        val fields = parts.fields.toMutableMap()
        for (text in listOf(fields[Field.ARGS].orEmpty(), if (isData) given else "")) inJson(text, fields)
        val name = Craft.inOneCase(listOf(tool, fields[Field.TOOL], call?.component1(), beforeData.find(given)?.groupValues?.get(1)).firstOrNull { !it.isNullOrEmpty() }.orEmpty())
        val craft = Craft.of(name) ?: inWords.find { (_, verbs) -> (listOf(wish) + said).any(verbs::containsMatchIn) }?.first
        val known = if (craft == Craft.WRITE || craft == Craft.RUN) null else Words.helpersDo(name)
        val target = fields[Field.TARGET].orEmpty()
        val sql = fields[Field.SQL]
        val body = fields[Field.BODY]
        val args = fields[Field.ARGS].orEmpty()
        val who = fields[Field.WHO].orEmpty()
        val cwd = fields[Field.CWD]?.trim().orEmpty()
        val isOnDisk = Craft.of(name) in onDisk
        val spots = target.split('\n').map(String::trim).filter(String::isNotEmpty).distinct()
        /** POST https://api.example.com/v1: the address in it, or ''. For a tool that works on files settings.local is one of them. */
        fun linkOf(text: String?) = aLink.matchEntire(text.orEmpty())?.groupValues?.get(1)?.takeIf { isAddress(it) && (!isOnDisk || "://" in it) }.orEmpty()
        val isFarAway = tool.orEmpty().contains("ssh", ignoreCase = true)
        val host = (fields[Field.HOST] ?: if (isFarAway) target else "").trim().swap(userAt, "")
        val place = if (isAddress(host) || isFarAway && !fields[Field.HOST].isNullOrEmpty()) hostOf(host) else ""
        // An editor is told to create or to view; anything else is a command, and whatever stands around it may run as well.
        val told = fields[Field.COMMAND].orEmpty().takeUnless { craft == Craft.WRITE && toldToAnEditor.matches(it) }.orEmpty()
        val more = args.takeUnless(isInJson::containsMatchIn).orEmpty()
        val command = listOf(told, more).filter(String::isNotEmpty).joinToString(" ")
        val script = if (told.isEmpty() && craft != Craft.RUN) "" else listOf(command, words, if (craft == Craft.RUN) body.orEmpty() else "").filter(String::isNotEmpty).joinToString("\n")
        val home = if (place.isEmpty()) folder else ""
        val here = Here(cwd.ifEmpty { home }, listOf(home, cwd).filter(::isAbsolute).map { it.trimEnd('/') })
        fun acts(): List<Act> {
            fun isSeen(one: Act) = one.does.isNotEmpty() || one.isGrave
            val asked = toRun.find(wish)?.groupValues?.get(1).orEmpty()
            val alsoAsked = if (isAddress(asked) || !adds(asked, script)) emptyList() else scriptDoes(asked, here).filter(::isSeen)
            if (script.isNotEmpty()) return (if (place.isEmpty()) does(script, here) else elsewhere("在 $place 上", does(script, here), otherOf(host))) + alsoAsked
            listOf(body, args, given).find { aPatch.containsMatchIn(it.orEmpty()) }?.let { return patchDoes(it, here) }
            if (craft == Craft.DATA && (!sql.isNullOrEmpty() || words.isNotEmpty())) return queries(sql ?: words)
            val done = if (craft == Craft.WRITE || isAddress(words)) emptyList() else scriptDoes(words, here)
            if (alsoAsked.isNotEmpty() || done.any(::isSeen)) return done + alsoAsked
            if (craft == Craft.WEB) return listOf(Act(ActKind.READ, Words.human(sql)?.takeIf { Words.hasHan(sql.orEmpty()) && it.length <= 20 }?.let { "上网查「$it」" } ?: "上网查东西"))
            if (craft == Craft.SEND) {
                val to = mail.find(who.ifEmpty { "$target $wish" })?.value ?: Words.human(who).orEmpty()
                return listOf(Act(ActKind.SEND, Words.beside(if (to.length in 1..40) Words.beside("给", to) else "", if (aMail.containsMatchIn(name + wish)) "发一封邮件" else "发一条消息"), true))
            }
            val isPlace = craft == Craft.NET || oneWord.matches(given) && (isAbsolute(given) || isFile(given))
            val texts = listOf(wish) + said + if (isPlace) given else ""
            val each = spots.filter { linkOf(it).isEmpty() && isPath(it) }
            val files = each.filter { path -> each.none { it.endsWith("/$path") } }.ifEmpty { listOfNotNull(texts.firstNotNullOfOrNull { somePath.find(it.swap(someAddress, ""))?.value }) }
            val heard = if (craft == Craft.WRITE) emptyList() else texts.flatMap { it.split(betweenWords) }
            val address = (listOf(fields[Field.URL], host) + spots + who + heard).map(::linkOf).find(String::isNotEmpty)
            if (address != null && !(isOnDisk && files.isNotEmpty())) {
                val file = files.firstOrNull().orEmpty()
                val how = "$name $wish"
                return listOf(when {
                    goesUp.containsMatchIn(how) -> if (file.isEmpty()) links(address, "PUT") else uploads(file, address)
                    comesDown.containsMatchIn(how) -> downloads(address, fields[Field.TO] ?: file, here)
                    else -> links(address, if (craft == Craft.DROP) "DELETE" else if (craft == Craft.WRITE) "PUT" else fields[Field.METHOD]?.ifEmpty { null } ?: method.find("$wish $target $given")?.value, body != null)
                })
            }
            val paths = files.ifEmpty { if (craft == Craft.DROP) listOf(cwd) else emptyList() }
            val path = paths.firstOrNull().orEmpty()
            return listOfNotNull(when {
                path.isEmpty() && craft == Craft.READ && cwd.isNotEmpty() -> looksInto(cwd)
                path.isNotEmpty() && craft == Craft.DROP -> if (isFile(path)) drops(paths) else dropsThings(paths)
                path.isNotEmpty() && craft == Craft.MOVE -> moves("移到", paths, fields[Field.TO].orEmpty(), here)
                path.isNotEmpty() && craft == Craft.WRITE -> writes(paths, here)
                path.isNotEmpty() && (craft == Craft.READ || craft == Craft.FIND) -> reads(paths, here)
                craft == Craft.FIND -> Act(ActKind.READ, "找文件")
                // Nobody can see from here what it is about, only what sort of thing it is.
                known != null || craft == null && name.isEmpty() && given.isEmpty() -> null
                else -> Act(craft?.deed ?: ActKind.RUN, "", craft == Craft.DROP || isDangerous("${name.replace('_', ' ')} $detail"))
            })
        }
        // Without a tool nobody can tell whether a text is only a text.
        val isNamed = !tool.isNullOrEmpty()
        val texts = (if (isNamed) emptyList() else (listOf(body.orEmpty(), more) + spots.filter { linkOf(it).isEmpty() }).flatMap { it.split('\n') }.map { line -> labelled.find(line)?.groupValues?.get(2) ?: line }) + if (isNamed && craft != Craft.RUN) emptyList() else parts.aside
        val isSuspect = scriptDoes(texts.joinToString("\n"), here).any { it.isGrave }
        Found(acts() + if (isSuspect) listOf(hidden) else emptyList(), craft, name, known, said, fields[Field.THEN])
    }

    /** What stands before the wish itself: 请求, 是否允许, 权限变更：. */
    private val asking = pattern("""^(?:(?![\u3400-\u9fff]*(?:命令|脚本))[\u3400-\u9fff]{2,6}[：:]|(?:我|它)?(?:请求|申请|想要|要求|希望|需要|打算|准备|想|请)|是否|能否|可否|能不能|可不可以|要不要|可以|""" +
        """[你您]?(?:同意|批准|授权|允许|确认)(?:我|它|Kin|Claude(?: Code)?|Codex|Antigravity|AGY|Gemini)?)\s*""", RegexOption.IGNORE_CASE)
    /** Words that ask for something and do not say for what. */
    private val saysNothing = pattern("""^(?:执行|运行|使用|调用|访问|连接|写入?|修改|编辑|读取?|查看|打开|更新|删除|操作|继续|处理|应用)?(?:一?[条个些下次]|以下的?|下面的?|这[条个些])?\s*(?:shell|bash|终端)?\s*""" +
        """(?:命令|脚本|操作|工具|文件|网络|外网|网址|目录|文件夹|(?:更多|额外)?权限|请求|步骤|程序|代码|补丁|改动)?$""", RegexOption.IGNORE_CASE)
    /** Words of a machine: 执行 rm -rf build, 发送 POST 请求. */
    private val aMachines = pattern("""\b(?:GET|POST|PUT|PATCH|DELETE|HTTPS?|shell|bash)\b|(?:[：:]|^执行|^运行|^跑)\s*[\w.\$/~`-]""", RegexOption.IGNORE_CASE)
    private val leads = pattern("^(?:把|将|给|向|往|从|在|用|让|替|为|对|按|先|再|另|临时|直接|自动|批量|顺便)")
    private val notAWish = pattern("^(?:更|额外|网络|权限|[一两三这那其你我他她它])")
    private val asked = pattern("[吗么呢]?[。？?]*$")
    /** The wish in a helper's own words, or '' where they hold none, or where a path was torn out of them. */
    private fun ownWish(text: String): String {
        var says = Words.whole(text, isExact = true) { it }.orEmpty().swap(asked, "")
        var wish = ""
        for (i in 0 until 6) {
            val next = says.swap(asking, "")
            val isAsked = i > 0 && wish.isEmpty() && says.isNotEmpty() && Words.hasHan(says.take(1)) && !notAWish.containsMatchIn(says)
            if ((Verbs.at(says) != null || leads.containsMatchIn(says) || isAsked) && !saysNothing.containsMatchIn(says) && !aMachines.containsMatchIn(says)) wish = says
            if (next == says) break
            says = next
        }
        return if (wish.length <= 44) wish else wish.split('，').reduce { said, part -> if (said.length + part.length < 40) "$said，$part" else said }
    }

    /** What cannot be undone although no command says so. */
    private val forGood = pattern("""删|清空|清除|移除|抹掉|格式化|重置|强制|强行|覆盖|丢弃|卸载|注销|付款|支付|买|下单|订单|预订|订[购票位餐]|转账|汇款|退款|发布|群发|发[送出]?.{0,12}(?:邮件|短信|消息)|公开|不可恢复|找不回|管理员""")
    /** 期间读数会暂停一小会儿 tells what happens; 共 214 个文件 does not. */
    private val tells = pattern("[会将要能可不把被让使得需才以便因]|之?[后前]|期间|，")
    private val aPrivatePart = pattern("""（(?:私密的内容|内容已撤回|内容暂时无法读取)）|@kin-ref:[\w-]*|^\s*…\s*$""")
    private const val PRIVATE_PART = "（私密的内容）"
    private val toExecute = pattern("""^\s*(?:执行|运行|跑|(?:[\w' ]*\bto )?(?:run|use|execute)\b)\s*(?:命令|脚本|command)?\s*[：:]?""", RegexOption.IGNORE_CASE)
    private val stops = pattern("""[\s，。；：、！？…,.;:!?'"`「」（）()]""")
    /** What of a text would be missed if it were left out. */
    private fun core(text: String) = text.swap(aPrivatePart, "").swap(asking, "").swap(toExecute, "").swap(stops, "")
    private fun adds(text: String, to: String) = core(text).let { it.isNotEmpty() && it !in core(to) }
    private val blankLines = pattern("""^\s*\n""")
    private val endsWithColon = pattern("[：:]$")

    /** What a request asks for. The helper's own title counts where one can see that it speaks of what is really done. */
    fun says(request: Request, folder: String? = null, who: String? = null): RequestWords {
        val title = request.summary.orEmpty()
        val summary = Words.unsigned(title, who).swap(aPrivatePart, "").trim()
        val detail = request.detail.orEmpty().swap(blankLines, "").trimEnd().swap(aPrivatePart, PRIVATE_PART)
        val wanted = generateSequence(summary) { said -> said.swap(asking, "").takeIf { it != said } }.last()
        val found = requestDoes(request.tool, wanted, detail, folder.orEmpty())
        val acts = found.acts
        val (deed, isGraveDeed) = Commands.together(acts)

        fun isBelieved(wish: String) = wish.isNotEmpty() && acts.all { it.deed.isMeantBy(wish) }
        val plain = ownWish(Words.unsigned(request.plain, who))
        val wish = if (isGraveDeed && (deed.isNotEmpty() || acts.size > 1) || Commands.OUTSIDE in deed) "" else listOf(plain, ownWish(summary)).find(::isBelieved).orEmpty()
        val somehow = found.craft?.somehow ?: if (found.name.isEmpty()) "做一件事" else "用一个工具"
        val others = Words.inARow(acts.map { it.at }.filter { it !in wish })
        val says = if (wish.isNotEmpty() && others.isNotEmpty()) Words.beside("$wish，要连到", others) else wish.ifEmpty { deed }.ifEmpty { if (acts.size > 1) "运行几条命令" else found.known ?: somehow }.trim()

        val isGeneral = wish.isEmpty() && deed.isEmpty() && found.known == null
        val isGuess = isGeneral || wish.isNotEmpty() && acts.any { it.does.isEmpty() || it.deed == ActKind.RUN }
        // What comes of a thing that was sent nobody can see from here.
        val isGrave = isGraveDeed || acts.all { it.does.isEmpty() || it.deed == ActKind.SEND } && forGood.containsMatchIn(wanted + found.said.joinToString(","))
        val hasDetail = adds(detail, says)
        val isSilent = saysNothing.containsMatchIn(wanted) || Craft.inOneCase(wanted) == found.name
        val hasTitle = adds(Words.unsigned(title, who), says + detail) && !(hasDetail && isSilent)
        val lines = listOf(if (hasDetail) detail else "", if (hasTitle) title.swap(aPrivatePart, PRIVATE_PART) else "").filter(String::isNotEmpty)
        // Where the title is not certain, the tool goes by its own name.
        val tool = request.tool?.takeIf { lines.isNotEmpty() && isGuess && found.craft != Craft.RUN && it !in detail }
        val sentences = found.said.filter { it.length > 5 && Words.unsigned(it) == it && tells.containsMatchIn(it) && !endsWithColon.containsMatchIn(it) && adds(it, says) }.take(3).mapNotNull { Words.whole(it) }
        return RequestWords(
            does = says,
            then = listOf(request.means, request.plain.takeIf { wish != plain && isBelieved(plain) }, found.then, sentences.joinToString("，")).firstNotNullOfOrNull { line -> Words.whole(line)?.removeSuffix("。")?.ifEmpty { null } },
            command = (listOfNotNull(tool) + lines).joinToString("\n").ifEmpty { null },
            isOpen = lines.isNotEmpty() && (isGrave || isGuess), isGeneral = isGeneral, isForOnce = isGrave || acts.any { it.deed == ActKind.PUSH },
        )
    }
}

/** What a helper says about its own work, in Chinese or in the words of the command-line tools. */
internal object Progress {
    /** Something is over, or that is how it stands: 构建完成, 找到 3 处, 需要更多权限. */
    private val stands = pattern("完(?![善整全])|好了|了(?!解)|通过|失败|成功|没|不|无法|找到|需要|已(?!知)|正常|一致|一样|结束|超时|卡住|是(?!否|谁|哪|什么)|^暂?停")
    /** 逐条核对, 把照片分类: how something is done, and with what, stands before the verb. */
    private val how = pattern("^(?:逐[一条个步项页行份张层段]|一一|分别|分批|仔细|认真|快速|全面|批量|自动|手动|并行|同时|初步|进一步|再次|继续|重新|彻底|顺便|从头)地?")
    private val withWhat = pattern("^(?:用(?![户时量途处例])|把(?![握柄关])|给(?!定)|向(?![量来])|往(?![来往年])|从(?![前来])|跟(?!着)|对(?![话方象应错照比])|按(?![钮时])|为(?![什何了])|替(?!代)|将|根据|依照|针对|围绕|沿着)")

    /** A verb of the command-line tools: what it is while it lasts, with nothing behind it, and once it is over. */
    private class English(stem: String, val doing: String, val alone: String, val over: String) { val stem = pattern("^(?:$stem)(?:[a-z]?(?:ing|ed|e)|y)?(?: for| at)?$") }
    private val verbs by lazy { listOf(
        English("read|view|open|inspect|look(?:ing|ed)? at|load", "看", "看材料", "看过了"), English("brows|visit|navigat|fetch", "看", "看网页", "看过了"),
        English("search|grep|find|found|look(?:ing|ed)? for|locat|scan|list", "找", "找东西", "找过了"), English("analy[sz]|review|examin|explor|investigat|study", "分析", "分析", "分析过了"),
        English("edit|updat|modif|chang|patch|refactor|rewrit|improv|adjust", "改", "改文件", "改好了"), English("writ|wrote|creat|add|draft|generat|implement", "写", "写文件", "写好了"),
        English("delet|remov|clean", "删", "清理", "删掉了"), English("run|ran|execut|launch", "跑", "做", "跑完了"), English("install", "装", "装要用的东西", "装好了"),
        English("download|pull|clon", "下载", "下载", "下载好了"), English("upload|push|publish", "上传", "上传", "上传好了"), English("(?:re)?(?:build|built|compil|bundl)", "构建", "构建", "构建好了"),
        English("lint|(?:type|double)?-?check|verif|validat|confirm", "检查", "检查", "检查过了"), English("test", "测试", "测试", "测试过了"), English("debug", "找", "找毛病", "找过毛病了"), English("fix|resolv|repair", "修", "修毛病", "修好了"),
        English("format", "整理", "整理格式", "整理好了"), English("commit", "提交", "提交改动", "提交好了"), English("deploy", "部署", "部署", "部署好了"), English("translat", "翻译", "翻译", "翻译好了"),
        English("summari", "总结", "总结", "总结好了"), English("compar", "比较", "比较", "比较过了"), English("calculat|comput|count", "计算", "计算", "算好了"), English("draw|plot|render", "画", "画图", "画好了"),
        English("restart|reload", "重启", "重启", "重启好了"),
    ) }
    private fun signs(vararg rows: Pair<String, String>) = rows.map { (signs, says) -> pattern(signs) to says }
    private val things by lazy { signs(
        "^(?:unit |integration |e2e |all |full )*(?:tests?|test suite|specs?|test cases?)$" to "测试", "^(?:source |existing |relevant )*(?:code(?:base)?|source|repo(?:sitory)?|implementation)$" to "代码",
        "^project(?: structure)?$" to "项目", "^(?:relevant |related |project |source |multiple |some )*files?$" to "文件", "^(?:docs?|documentation|readme)$" to "文档", "^(?:error |server )?logs?$" to "日志",
        "^(?:recent |local )*(?:changes|diffs?|patch(?:es)?|edits?)$" to "改动", "^(?:config(?:uration)?|settings)(?: file)?$" to "设置", "^(?:project )?(?:dependencies|packages|deps)$" to "要用的东西",
        "^(?:results?|output|answers?)$" to "结果", "^(?:images?|screenshots?)$" to "图片",
    ) }
    /** What stands by itself. */
    private val sentences by lazy { signs(
        """^(?:waiting for|awaiting|needs?|requires?|requesting) (?:your |user |human )?(?:approval|permission|confirmation|review)\b|^(?:approval|permission|confirmation) (?:is )?(?:needed|required|requested)\b""" to "等待审批",
        """^(?:waiting|idle|sleeping|paused)\b""" to "正在等", """\bretrying\b|^(?:reconnecting|trying again)\b""" to "正在再试一次", """^connecting\b""" to "正在连接",
        """^(?:thinking|reasoning|pondering|considering|reflecting)\b""" to "正在想", """^(?:planning|updat\w+ (?:the |my )?(?:plan|todos?|todo list)|creating (?:a |the )?plan)\b""" to "正在想怎么做",
        """^(?:working|processing|running|executing|in progress|busy)(?: on it)?$""" to "正在做", """^(?:searching the web|web search)\b""" to "正在上网查",
        """^(?:starting|initiali[sz]ing|booting|preparing|setting up|loading)(?: (?:up|the )?(?:session|environment|context|workspace|sandbox|model|agent))?$""" to "正在准备",
        """^(?:compacting|compressing|summari[sz]ing) (?:the |this )?(?:conversation|context|history)\b""" to "正在理前面说过的话",
        """^(?:generating|writing|composing|drafting) (?:the |a |its |final )*(?:response|answer|reply|message)\b|^(?:generating|responding|answering)$""" to "正在写回答",
        """^applying (?:the |a )?(?:patch|changes|edits?|diff)\b""" to "正在改文件", """^(?:almost done|finali[sz]ing|wrapping up)\b""" to "快好了", """^(?:queued|pending|scheduled)$""" to "排着队",
        """^(?:(?:all|task|work|turn|everything) (?:is )?)?(?:done|finished|completed?|success(?:ful(?:ly)?)?|succeeded)(?: in \S+(?: \S+)?)?$""" to "做完了",
        """\b[1-9]\d* (?:tests? )?fail(?:ed|ing|ures?)\b|^(?:some )?(?:tests?|checks?) fail(?:ed|ing)?\b""" to "有测试没通过",
        """^(?:all |\d+ |\d+/\d+ )*(?:tests?|checks|specs) (?:are |have )?(?:all )?(?:pass(?:ed|ing)?|succeeded)\b|^(?:tests?: )?(?:0 failed, )?\d+ passed\b""" to "测试都通过了",
        """^build (?:failed|error)\b|^failed to (?:compile|build)\b""" to "构建没成", """^build (?:succeeded|successful|completed?|passed|finished)\b|^compiled successfully\b""" to "构建好了",
        """^(?:failed|error|fatal|exception|traceback|command failed)\b|\b(?:timed out|denied|refused|not found)$""" to "这一步没成", """^(?:interrupted|cancell?ed|aborted|stopped)\b""" to "停下了",
    ) }

    private val littleWords = pattern("""^(?:(?:the|a|an|your|my|this|these|to|in|into|for|from|with|at|file|files|folder)\s+|["'`“])+|["'`”]+$""", RegexOption.IGNORE_CASE)
    private val someFiles = pattern("""(\d+) (?:\w+ )?files?""", RegexOption.IGNORE_CASE)
    private val whichOne = pattern(" (?:in|for|from|of|on|with|about) .*$")
    private val aSite = pattern("^https?://", RegexOption.IGNORE_CASE)
    private val firstWord = pattern("""^\S+""")
    private val latin = pattern("[A-Za-z]{2}")
    /** What the words behind an English verb are about, in ours; '' when that is not certain. */
    private fun thing(text: String): String {
        val said = text.swap(littleWords, "")
        someFiles.matchEntire(said)?.let { found -> return Words.howMany(found.groupValues[1].toIntOrNull() ?: 0, "个文件") }
        things.find { it.first.containsMatchIn(said.lowercase().swap(whichOne, "")) }?.let { return it.second }
        val first = firstWord.find(said)?.value.orEmpty()
        return when {
            aSite.containsMatchIn(said) -> Commands.hostOf(said)
            first == said && said.any { it == '/' || it == '\\' } || Commands.isFile(first) -> Words.underWay(first).first.orEmpty()
            else -> said.takeIf { Words.hasHan(it) && !latin.containsMatchIn(it) }.orEmpty()
        }
    }
    private const val A_COMMAND = "跑一条命令"
    private val aroundCommand = pattern("""^(?:[`"'\$\s]|(?:the |shell )?command:?\s)+|[`"'\s]+$""", RegexOption.IGNORE_CASE)
    /** 跑一遍测试: a command somebody is at, as far as it is known. */
    private fun atCommand(command: String): String =
        Commands.together(Commands.scriptDoes(command.swap(aroundCommand, ""), Here())).first.takeIf { it.length in 1..19 } ?: A_COMMAND

    /** Step 2/5, (12s · esc to interrupt), I'm: what stands around the words of a tool. */
    private val around = listOf(
        """^(?:\[\d+/\d+\]|(?:step|phase|turn) ?#?\d+(?: ?(?:/|of) ?\d+)?)\s*[:.–—-]?\s*""", """\s*[（(][^()（）]*(?:\besc\b|interrupt|tokens?|ctrl|\d ?s\b|[+-]\d+)[^()（）]*[)）]\s*$""", """[\s.…:]+$""",
        """^(?:(?:now|next|first|ok(?:ay)?),? )?(?:(?:let me|let's|i'll|i will|i'm|i am|is|going to) (?:now |first |also |going to )*)?""", " (?:now|first|again|next)$",
    ).map { pattern(it, RegexOption.IGNORE_CASE) }
    /** Bash(npm test), Read: notes.md, ReadFile notes.md, Using tool: Read. */
    private val calls = listOf(pattern("""^([A-Za-z]\w*)\s*[(:]\s*([\s\S]*?)\)?$"""), pattern("""^([A-Z][a-z]+(?:[A-Z][a-z]+)+|Shell|Bash|[a-z]+_[a-z_]+)(?:\s+([\s\S]+))?$"""),
        pattern("""^(?:using|calling)\b[\s:]*(?:the )?(?:tool\b)?[\s:]*["'`]?([\w-]+)""", RegexOption.IGNORE_CASE))
    private val anAddress = pattern("""^\w+://""")
    private val itsName = pattern("""^\w+:\s+""")
    private val verbFirst = pattern("""^([a-z-]+(?: (?:at|for)\b)?)\s*([\s\S]*)$""", RegexOption.IGNORE_CASE)
    private val isPast = pattern("(?:ed|ran|wrote|built|found)$", RegexOption.IGNORE_CASE)
    private val aFile = pattern("""^file\b""", RegexOption.IGNORE_CASE)
    private val aPackage = pattern("""[@\w./-]+""")
    private val theWeb = pattern("""\bweb\b|\binternet\b|\bonline\b""", RegexOption.IGNORE_CASE)
    private val aShare = pattern("""\d{1,3} ?%""")

    /** Running tests, Reading src/app.ts, Done: what the tools of the helpers say, in our words. */
    private fun fromEnglish(text: String): String {
        val said = around.fold(text) { left, signs -> left.replaceFirst(signs, "") }
        if (anAddress.containsMatchIn(said)) return ""
        if (said.startsWith('$')) return "正在${atCommand(said)}"
        calls.firstNotNullOfOrNull { call -> call.find(said)?.takeIf { Words.toolDoes(it.groupValues[1]) != null } }?.let { found ->
            val name = Craft.inOneCase(found.groupValues[1])
            val given = found.groupValues.getOrElse(2) { "" }
            val craft = Craft.of(name)
            val what = thing(given.swap(itsName, ""))
            if (craft == Craft.RUN && given.isNotEmpty()) return "正在${atCommand(given)}"
            return "正在" + if (what.isNotEmpty() && craft in setOf(Craft.READ, Craft.WRITE, Craft.NET)) Words.beside(if (craft != Craft.WRITE) "看" else if (name.startsWith("write")) "写" else "改", what) else Words.toolDoes(name)
        }
        val low = said.lowercase()
        sentences.find { it.first.containsMatchIn(low) }?.let { return it.second }
        val (verb, about) = verbFirst.find(said)?.destructured?.let { (verb, about) -> verb to about } ?: ("" to "")
        val known = verbs.find { it.stem.containsMatchIn(verb.lowercase()) }
            ?: return if (said.firstOrNull()?.let { it in 'a'..'z' || it == '.' } == true) atCommand(said).takeIf { it != A_COMMAND }?.let { "正在$it" }.orEmpty() else ""
        val what = thing(about).ifEmpty { about.takeIf { known.doing == "装" && aPackage.matches(it) }.orEmpty() }
        val isOver = isPast.containsMatchIn(verb.substringBefore(' ')) || verb.equals("read", true) && !aFile.containsMatchIn(about)
        if (verb.equals("found", true) && about.firstOrNull()?.let { it in '0'..'9' } == true) return Words.beside("找到", Words.howMany(about.takeWhile { it in '0'..'9' }.toIntOrNull() ?: 0, "处"))
        if (known.doing == "跑" && about.isNotEmpty() && what.isEmpty()) return if (isOver) "跑完了一条命令" else "正在${atCommand(about)}"
        if (theWeb.containsMatchIn(about)) return if (isOver) "上网查过了" else "正在上网查"
        return if (isOver) Words.beside(known.over, what) else if (aShare.matches(about)) "正在${known.alone}，$about" else "正在" + if (what.isEmpty()) known.alone else Words.beside(known.doing, what)
    }

    private val noise = pattern("""^(?:\[?(?:INFO|DEBUG|WARN|LOG)\]?[\s:]+|[^\p{L}\p{N}\p{Ps}\p{Pi}"'`/~.\$]+)+""")
    private val toolCall = pattern("""^在用\s+(\S+)$""")
    private val englishFirst = pattern("^[a-z-]+(?:ing|ed) ", RegexOption.IGNORE_CASE)
    private val someCommand = pattern("""^(?:正在)?(?:运行|执行|跑)(?:命令)?\s*[：:]?\s*`?([\w./~\$-]+(?: [^\u3400-\u9fff`]*)?)`?$""")
    private val lineNumbers = pattern("""(\.\w{1,8}):\d+(?:[-:]\d+)*""")
    private val waitsForYou = pattern("[，；]?[^，。；]*(?:揭晓|揭开)[^，。；]*")
    private val lastStop = pattern("[。；，]$")
    private val someBody = pattern("""^(\d+) 个人""")
    private val aStep = pattern("""^(第 ?\S+ ?步)[：:]\s*""")
    private val underWay = pattern("""^([\u3400-\u9fff]{2,4})中(?=$|[，。：\s\d（(])\s*(.?)""")

    /** 正在整理照片, 构建完成，全部测试通过: what a helper says it is doing. 正在 stands only before a verb. Null when nothing of it is for people. */
    fun says(text: String?): String? {
        val raw = text?.trim().orEmpty().take(1_000).swap(noise, "")
        toolCall.find(raw)?.let { return Words.toolDoes(it.groupValues[1])?.let { does -> "正在$does" } }
        val isHan = Words.hasHan(raw)
        val english = if (!isHan || englishFirst.containsMatchIn(raw)) fromEnglish(raw) else ""
        if (english.isNotEmpty() || !isHan) return english.ifEmpty { null }
        someCommand.find(raw)?.let { return "正在${atCommand(it.groupValues[1])}" }
        val (heard, isTorn) = Words.underWay(raw.swap(lineNumbers, "$1"))
        val says = heard.orEmpty().swap(waitsForYou, "").swap(lastStop, "").swapFirst(someBody) { Words.howMany(it.groupValues[1].toIntOrNull() ?: 0, "个人") }.swap(aStep, "$1，").swapFirst(underWay) { found ->
            val (verb, next) = found.destructured
            if (Verbs.at(verb) == null) found.value else "正在$verb${if (next.isEmpty() || next in "，。：（(") "" else "，"}$next"
        }
        val what = says.swap(how, "")
        val verb = Verbs.at(what)
        return when {
            isTorn -> verb?.takeUnless { withWhat.containsMatchIn(what) }?.let { "正在$it" }
            !Words.goesOn(says) && !stands.containsMatchIn(says) && (verb != null || withWhat.containsMatchIn(what)) -> "正在$says"
            else -> says.takeIf(Words::hasHan)
        }
    }
}
