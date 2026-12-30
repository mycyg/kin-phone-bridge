package dev.kinbridge.ui.screens.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Checkpoint
import dev.kinbridge.ui.FilePreviewUi
import dev.kinbridge.ui.Goal
import dev.kinbridge.ui.GoalState
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Recipe
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Room
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.Fold
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.screens.Field
import dev.kinbridge.ui.screens.FileContent
import dev.kinbridge.ui.screens.Hint
import dev.kinbridge.ui.screens.Notices
import dev.kinbridge.ui.screens.Sheet
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import dev.kinbridge.ui.word
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the sheet with the results opens at. */
internal enum class Corner { FILES, TRAIL, WORDS, GOAL, RECIPES, RULES }

/** What came of a task, the way it went, and behind rows of their own the things one seldom needs. */
@Composable
internal fun ResultsSheet(task: WorkTask, room: Room?, corner: Corner, run: Ref?, from: Unfold?, vm: KinViewModel, deeds: TaskDeeds, onOpen: (WorkFile) -> Unit, close: () -> Unit) {
    LaunchedEffect(task.ref) { vm.tasks.readPoints(task) }
    Sheet("结果", close, from = from) {
        if (task.files.isEmpty()) Hint(if (task.running) "还在做，做出来的东西会放在这里" else "这次没有留下文件", Modifier.padding(vertical = 6.dp))
        Column(Modifier.fillMaxWidth()) {
            task.files.forEachIndexed { index, file ->
                if (index > 0) Hair()
                FileRow(file, { onOpen(file) })
            }
        }
        Words.gateSays(task)?.let { Hint(it) }
        val points = room?.checkpoints.orEmpty()
        if (points.isNotEmpty()) Trail(task, room, points, vm, startsOpen = corner == Corner.TRAIL)
        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            val stretches = remember(room?.events, task.busy) { stretchesOfWork(task, room) }
            Drawer("帮手的原话", stretches.isNotEmpty(), corner == Corner.WORDS) { Originals(task, room, stretches, run, vm) }
            Drawer("一直做到……", task.running || room?.goal != null, corner == Corner.GOAL, room?.goal?.let(Words::goalSays)) { Until(task, room?.goal, vm) }
            Drawer("存成做法", room?.recipes?.isNotEmpty() == true, corner == Corner.RECIPES) { Recipes(task, room?.recipes.orEmpty(), vm) }
            Drawer("放行过的命令", task.rules.isNotEmpty(), corner == Corner.RULES, Words.howMany(task.rules.size, "条")) { Rules(task) { deeds.forgetRules(task) } }
        }
        task.where?.let { Words(it, Modifier.padding(top = 4.dp), type.label, glassColors.ink3) }
    }
}

@Composable
private fun Drawer(title: String, isThere: Boolean, startsOpen: Boolean, value: String? = null, content: @Composable () -> Unit) {
    if (!isThere) return
    var isOpen by remember { mutableStateOf(startsOpen) }
    Fold(title, value = value, isOpen = isOpen, onOpen = { isOpen = it }) { content() }
}

@Composable
private fun PartTitle(title: String) = Words(title, Modifier.padding(top = 10.dp).semantics { heading() }, type.title3.copy(fontSize = 19.sp, lineHeight = 26.sp))

/** The way it went: places one can go back to. Each says first what would be undone. */
@Composable
private fun Trail(task: WorkTask, room: Room?, points: List<Checkpoint>, vm: KinViewModel, startsOpen: Boolean) {
    var chosen by remember { mutableStateOf(if (startsOpen) points.firstOrNull()?.ref else null) }
    PartTitle("走过的路")
    Column(Modifier.fillMaxWidth()) {
        points.forEach { point ->
            val isOpen = chosen == point.ref
            PointRow(point, isOpen) { chosen = if (isOpen) null else point.ref }
            Grows(isOpen) { WayBack(task, room, point, vm) { chosen = null } }
        }
    }
}

@Composable
private fun PointRow(point: Checkpoint, isOpen: Boolean, onPress: () -> Unit) {
    val colors = glassColors
    Row(
        Modifier.fillMaxWidth().glassClickable(16.dp, onClick = onPress).heightIn(min = 56.dp).padding(vertical = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(start = 4.dp).size(12.dp).glassKey(colors, 6.dp))
        Column(Modifier.weight(1f)) {
            Words(point.text)
            point.at?.let { Words(Words.sayWhen(it, System.currentTimeMillis()), style = type.small.withNumerals(), color = colors.ink3) }
        }
        GlassIcon(if (isOpen) GlassIcons.ChevronUp else GlassIcons.ChevronDown, colors.ink3, 15.dp)
    }
}

@Composable
private fun WayBack(task: WorkTask, room: Room?, point: Checkpoint, vm: KinViewModel, onDone: () -> Unit) {
    val notices = Notices.current
    val scope = rememberCoroutineScope()
    var isFailed by remember { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(point.ref, tries) {
        isFailed = false
        vm.tasks.compare(task, point).join()
        delay(300)
        isFailed = true
    }
    val change = room?.change?.takeIf { room.changeTo == point.ref }
    Column(Modifier.fillMaxWidth().padding(start = 30.dp, bottom = 12.dp), Arrangement.spacedBy(10.dp)) {
        when {
            change == null -> if (isFailed) Again({ tries++ }) else Waiting(lines = 1)
            change.files == 0 -> Hint("那之后还没动过什么")
            else -> {
                Words("回到这里，会收回那之后的改动：${Words.changeSays(change)}。", style = type.label, color = glassColors.ink2)
                val isBusy = task.busy.isNotEmpty()
                LivingGlassButton(if (isBusy) "等他们停下来才能回去" else "回到这里", {
                    vm.tasks.goBack(task, point)?.let { job ->
                        onDone()
                        scope.launch {
                            job.join()
                            if (vm.state.value.work.room?.before != null) notices.offer("回到那时候了") { vm.tasks.undoGoBack(task) }
                        }
                    }
                }, enabled = !isBusy)
            }
        }
    }
}

/** One stretch of a helper's work whose own words can be read. */
internal data class WorkStretch(val run: Ref, val by: Helper, val says: String?, val at: Long?)

internal fun stretchesOfWork(task: WorkTask, room: Room?): List<WorkStretch> {
    val told = room?.events.orEmpty().filter { it.run != null && it.by != null && it.weave == null }
        .map { WorkStretch(it.run!!, it.by!!, it.text?.lineSequence()?.firstOrNull { line -> line.isNotBlank() }?.trim(), it.at) }
    val running = task.busy.mapNotNull { busy -> busy.run?.let { WorkStretch(it, busy.helper, "正在做", busy.since) } }
    return (running + told.asReversed()).distinctBy { it.run }
}

@Composable
private fun Originals(task: WorkTask, room: Room?, stretches: List<WorkStretch>, first: Ref?, vm: KinViewModel) {
    var chosen by remember { mutableStateOf(first) }
    stretches.forEach { one ->
        val isOpen = chosen == one.run
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().glassClickable(16.dp) { chosen = if (isOpen) null else one.run }.heightIn(min = 52.dp).padding(vertical = 5.dp),
                Arrangement.spacedBy(11.dp), Alignment.CenterVertically,
            ) {
                FaceOf(one.by)
                Column(Modifier.weight(1f)) {
                    Words(listOfNotNull(one.by.name, one.at?.let { Words.sayTime(it) }).joinToString("  "), style = type.label.withNumerals(), lines = 1)
                    one.says?.let { Words(it.replace("`", "").replace("**", ""), style = type.small, color = glassColors.ink3, lines = 1) }
                }
                GlassIcon(if (isOpen) GlassIcons.ChevronUp else GlassIcons.ChevronDown, glassColors.ink3, 15.dp)
            }
            Grows(isOpen) { Original(task, room, one.run, vm) }
        }
    }
}

/** What a helper's program wrote, just as it is: only for whoever asks for it. */
@Composable
private fun Original(task: WorkTask, room: Room?, run: Ref, vm: KinViewModel) {
    var isRead by remember { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(run, tries) {
        isRead = false
        vm.tasks.readOutput(task, run)?.join()
        delay(120)
        isRead = true
    }
    val output = room?.output?.takeIf { room.outputOf == run }?.text
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
        when {
            output == null -> if (isRead) Again({ tries++ }) else Waiting(lines = 3)
            output.isBlank() -> Hint("还没有写下什么")
            else -> {
                CodeWell(output.trimEnd(), wraps = true)
                if (room.outputNext != null) LivingGlassButton("再往下看", { vm.tasks.moreOutput(task) })
            }
        }
    }
}

/** 一直做到……: agreed once, and they go on by themselves until it holds. */
@Composable
private fun Until(task: WorkTask, goal: Goal?, vm: KinViewModel) {
    var isWriting by remember { mutableStateOf(false) }
    when {
        isWriting -> UntilField(goal, { isWriting = false }) { text, most -> vm.tasks.setGoal(task, text, most); isWriting = false }
        goal == null -> {
            Hint("说好做到什么为止，他们会自己接着做，做到了再告诉你。")
            LivingGlassButton("定一个", { isWriting = true })
        }
        else -> {
            Words(goal.text, style = type.voiceM)
            goal.because?.let { Hint(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (goal.state != GoalState.REACHED) {
                    val isResting = goal.state == GoalState.RESTING
                    LivingGlassButton(if (isResting) "接着盯" else "先停一停", { vm.tasks.restGoal(task, !isResting) })
                }
                LivingGlassButton("改一改", { isWriting = true })
                LivingGlassButton("不盯了", { vm.tasks.dropGoal(task) })
            }
        }
    }
}

@Composable
private fun UntilField(goal: Goal?, onBack: () -> Unit, onSet: (String, Int) -> Unit) {
    var text by remember { mutableStateOf(goal?.text.orEmpty()) }
    var most by remember { mutableIntStateOf(goal?.atMost ?: 12) }
    Field(text, "做到什么为止，说清楚一点", multi = true) { text = it }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Words("最多看几次", Modifier.weight(1f), type.label, glassColors.ink2)
        StepKey(GlassIcons.Minus, "少一次", most > 1) { most-- }
        Words(most.toString(), Modifier.padding(horizontal = 6.dp), type.body.withNumerals(), lines = 1)
        StepKey(GlassIcons.Plus, "多一次", most < 50) { most++ }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LivingGlassButton("就到这里", { onSet(text, most) }, enabled = text.isNotBlank())
        LivingGlassButton("算了", onBack)
    }
}

@Composable
private fun StepKey(icon: ImageVector, about: String, isEnabled: Boolean, onPress: () -> Unit) = RoundKey(icon, about, onPress, isEnabled = isEnabled)

@Composable
private fun Recipes(task: WorkTask, recipes: List<Recipe>, vm: KinViewModel) {
    recipes.forEach { one ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Words(one.title)
                one.text?.let { Hint(it, lines = 3) }
            }
            if (one.ready) LivingGlassButton("存下来", { vm.tasks.keepRecipe(task, one) })
        }
    }
}

@Composable
private fun Rules(task: WorkTask, onForget: () -> Unit) {
    task.rules.forEach { Words(it.text, style = type.label, color = glassColors.ink) }
    Hint("做完之前，同样的事不再问你")
    LivingGlassButton("都收回", onForget)
}

/** A file on a pane of its own, there at once: what is in it comes after. */
@Composable
internal fun OpenFile(file: WorkFile, preview: FilePreviewUi?, onRead: () -> Job?, close: () -> Unit) {
    var isFailed by remember(file.ref) { mutableStateOf(false) }
    var tries by remember(file.ref) { mutableIntStateOf(0) }
    LaunchedEffect(file.ref, tries) {
        isFailed = false
        onRead()?.join()
        delay(200)
        isFailed = true
    }
    Sheet(file.kind.word, close) {
        Words(file.name, style = type.label, color = glassColors.ink3, lines = 2)
        if (preview != null) FileContent(preview) else if (isFailed) Again({ tries++ }) else Waiting(lines = 6)
    }
}
