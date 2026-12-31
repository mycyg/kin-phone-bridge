package dev.kinbridge.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.kinbridge.ui.*
import dev.kinbridge.ui.actions.Slow
import dev.kinbridge.ui.screens.settings.*
import dev.kinbridge.ui.theme.labelZh
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf

/** 设置: a list of everything, and the page one has gone into. */
@Composable
internal fun SettingsScreen(state: KinUiState, vm: KinViewModel) {
    val s = state.settings
    val now by rememberMinute()
    val reveal = remember { Reveal() }
    var aboutHer by rememberSaveable { mutableStateOf<String?>(null) }
    val open = state.housePage
    val back = { vm.selectHousePage(null) }
    val setUp = { vm.selectHousePage(HousePage.RELAY) }
    val isSetUp = s.baseUrl.isNotBlank() && s.phoneToken.isNotBlank()
    val link = state.connectivity.linkState
    val companion by vm.companionState.collectAsStateWithLifecycle()
    // Without its switch the page is not there, whoever asks for it.
    LaunchedEffect(open, s.companionFeatureEnabled) { if (open == HousePage.COMPANION && !s.companionFeatureEnabled) vm.selectHousePage(null) }

    CompositionLocalProvider(LocalMinute provides now, LocalReveal provides reveal) {
        Within(
            open, back,
            list = { isAwake ->
                HouseList(
                    rememberStandings(state, isSetUp, now, companion.running), s.companionFeatureEnabled, isAwake,
                    setCompanion = { vm.saveSettings(s.copy(companionFeatureEnabled = it)) }, open = vm::selectHousePage,
                    find = { find ->
                        reveal.wanted = find
                        vm.selectHousePage(find.page)
                    },
                )
            },
        ) { shown ->
            when (shown) {
                HousePage.HERSELF -> HerselfPage(state.house, state.shelf.traits, Slow.TIDY_TRAITS in state.busy, aboutHer, { aboutHer = it }, link, isSetUp, vm, setUp, back)
                HousePage.RHYTHM -> RhythmPage(state.house, s, state.now.sky, link, isSetUp, vm, setUp, back)
                HousePage.PLACE -> PlacePage(s, state.now.sky, vm, back)
                HousePage.COLOUR -> ColourPage(s, state.now.sky, vm, back)
                HousePage.CHATS -> ChatsPage(state.house, state.dialogue.speech != null, link, isSetUp, vm, setUp, back)
                HousePage.RELAY -> RelayPage(s, link, vm, back)
                HousePage.HEALTH -> HealthPage(state.house, state.now, Slow.CHECK_HEALTH in state.busy, link, isSetUp, vm, setUp, back)
                HousePage.PHONE -> PhonePage(s, runningNow(state, companion.running), vm, back)
                HousePage.PRIVACY -> PrivacyPage(s, vm, back)
                HousePage.COMPANION -> CompanionControlSheet(vm, back)
            }
        }
    }
}

/** What Kin is doing on this phone at this minute; nothing is said of what is not going on. */
private fun runningNow(state: KinUiState, isCompanionOn: Boolean): List<String> = listOfNotNull(
    "正在录你说的话。".takeIf { state.dialogue.voiceRecording },
    "正在替你看着工作室。".takeIf { state.studio.watchServiceActive },
    "陪伴设备开着。".takeIf { state.settings.companionFeatureEnabled && isCompanionOn },
)

/** How everything stands, for the end of each line of the list. What is not known is not said. */
@Composable
private fun rememberStandings(state: KinUiState, isSetUp: Boolean, now: Long, isCompanionOn: Boolean): ImmutableMap<HousePage, Standing> {
    val s = state.settings
    val house = state.house
    val link = state.connectivity.linkState
    val traits = state.shelf.traits.count { !it.retired }
    val colors = glassColors
    return remember(s, house, link, traits, isSetUp, now, isCompanionOn, colors) {
        val given = s.permissions
        val missing = given?.let { missingLeaves(s, it).size } ?: 0
        val links = house.takeIf { it.wechat != null || it.feishu != null }?.let(Words::channelsSay)
        persistentMapOf(
            HousePage.HERSELF to Standing(if (traits > 0) Words.howMany(traits, "条性子") else null),
            HousePage.RHYTHM to Standing(house.pace?.word),
            HousePage.PLACE to Standing(s.sceneId.labelZh) { PlaceBead(s.sceneId, 28.dp) },
            HousePage.COLOUR to Standing(saysColour(s.colourConfig)) { Drop(colors.lum, colors.depth, 28.dp) },
            HousePage.CHATS to Standing(links),
            HousePage.RELAY to Standing(saysLink(link, isSetUp)),
            HousePage.HEALTH to Standing(house.health?.let { Words.healthSays(it, now) }),
            HousePage.PHONE to Standing(if (given == null) null else if (missing == 0) "都好" else "还差${Words.howMany(missing, "样")}"),
            HousePage.PRIVACY to Standing(saysHowOften(s)),
            HousePage.COMPANION to Standing(if (isCompanionOn) "开着" else null),
        )
    }
}
