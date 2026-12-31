package dev.kinbridge.ui

import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.MenuState
import dev.kinbridge.ui.glass.ShellState
import dev.kinbridge.ui.screens.almanacTitles

/** The names of the four places, as they stand under their signs. */
internal val KinTab.title: String
    get() = when (this) {
        KinTab.PRESENCE -> "此刻"
        KinTab.ALMANAC -> "日历册"
        KinTab.STUDIO -> "工作室"
        KinTab.SETTINGS -> "设置"
    }

/** The ways through the app that begin outside a page: in the small menus of the dock, and on a card. */
internal class Ways(
    private val vm: KinViewModel, private val shell: ShellState, private val menus: MenuState, private val lookOutside: () -> Unit,
) {
    fun almanac(tab: AlmanacTab) {
        vm.selectAlmanacTab(tab)
        vm.selectTab(KinTab.ALMANAC)
    }

    /** A sign of the dock. The one of the page that is open already leads back to where that page begins. */
    fun select(tab: KinTab, isHere: Boolean) = when {
        !isHere -> vm.selectTab(tab)
        tab == KinTab.STUDIO -> vm.selectTask(null)
        tab == KinTab.SETTINGS -> vm.selectHousePage(null)
        else -> Unit
    }

    fun write() = vm.talk()

    fun speak() = vm.setVoiceActive(true)

    private fun task(id: String?) {
        vm.selectTask(id)
        vm.selectTab(KinTab.STUDIO)
    }

    private fun newTask() {
        task(null)
        shell.wantsNewTask = true
    }

    /** What a long press on a sign of the dock offers. */
    fun openMenu(tab: KinTab, state: KinUiState) = menus.open(tab.title, linesOf(tab, state))

    private fun linesOf(tab: KinTab, state: KinUiState): List<MenuItem> = when (tab) {
        KinTab.PRESENCE -> listOf(
            MenuItem("发送消息", act = ::write),
            MenuItem("语音对话", act = ::speak),
            MenuItem("查看天气", act = lookOutside),
            MenuItem("全局搜索", opensGroup = true, keepsOpen = true) { find(state) },
        )
        KinTab.ALMANAC -> almanacLines(state)
        KinTab.STUDIO -> taskLines(state, most = 5) + MenuItem("新任务", opensGroup = true, act = ::newTask)
        KinTab.SETTINGS -> settingLines(state)
    }

    private fun almanacLines(state: KinUiState): List<MenuItem> = AlmanacTab.entries.map { tab ->
        val isHere = state.selectedTab == KinTab.ALMANAC && state.almanac.subTab == tab
        MenuItem(almanacTitles[tab.ordinal], isChosen = isHere) { almanac(tab) }
    }

    /** What waits for a word first, then what is being done. */
    private fun taskLines(state: KinUiState, most: Int = Int.MAX_VALUE): List<MenuItem> = (state.work.of(TaskGroup.NEEDS_YOU) + state.work.of(TaskGroup.UNDER_WAY))
        .take(most)
        .map { task -> MenuItem(task.title, detail = if (task.group == TaskGroup.NEEDS_YOU) "等待审批" else null) { task(task.ref.raw) } }

    private fun settingLines(state: KinUiState): List<MenuItem> =
        HousePage.visible(state.settings.companionFeatureEnabled).map { page -> MenuItem(page.label) { vm.openHouse(page) } }

    /** Everything one can go to, by its name. */
    fun find(state: KinUiState) = menus.open("全局搜索", hint = "想去哪里，或者找哪件事") {
        listOf(
            MenuItem("发送消息", act = ::write),
            MenuItem("语音对话", act = ::speak),
            MenuItem("悄悄话", act = vm::openShutter),
            MenuItem("新任务", act = ::newTask),
        ) + KinTab.entries.mapIndexed { i, tab ->
            MenuItem(tab.title, opensGroup = i == 0) { vm.selectTab(tab) }
        } + almanacLines(state).mapIndexed { i, line -> line.copy(opensGroup = i == 0) } +
            taskLines(state).mapIndexed { i, line -> line.copy(opensGroup = i == 0) } +
            settingLines(state).mapIndexed { i, line -> line.copy(opensGroup = i == 0) }
    }
}

internal fun signOf(tab: KinTab) = when (tab) {
    KinTab.PRESENCE -> GlassIcons.Presence
    KinTab.ALMANAC -> GlassIcons.Almanac
    KinTab.STUDIO -> GlassIcons.Studio
    KinTab.SETTINGS -> GlassIcons.Settings
}
