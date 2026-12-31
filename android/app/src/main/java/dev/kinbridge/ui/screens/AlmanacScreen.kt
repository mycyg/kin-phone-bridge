package dev.kinbridge.ui.screens

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.AlmanacTab
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.parsePreview
import dev.kinbridge.ui.glass.LivingGlassTabs
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.SceneFrameClock
import dev.kinbridge.ui.screens.almanac.days.DaysTab
import dev.kinbridge.ui.screens.almanac.days.LocalShelfWish
import dev.kinbridge.ui.screens.almanac.days.overTheEdges
import dev.kinbridge.ui.screens.almanac.memory.MemoryTab
import dev.kinbridge.ui.screens.almanac.pages.PagesTab
import dev.kinbridge.ui.screens.almanac.people.PeopleTab
import dev.kinbridge.ui.screens.almanac.people.PersonOver
import dev.kinbridge.ui.screens.almanac.people.rememberPeopleRoom
import dev.kinbridge.ui.screens.almanac.people.stepsAside
import dev.kinbridge.ui.theme.SkyProjection
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal val almanacTitles = listOf("日子", "书页", "记忆", "人物")
private val Leafing = LivingMotion.springOf(230f, 28f, 0.5f)

/**
 * The book of days: four parts under one row of names, side by side. A finger draws them sideways, and the light under the names goes
 * with it. Every part scrolls by itself. Somebody she knows lies over the whole book while one looks at them.
 */
@Composable
internal fun AlmanacScreen(state: KinUiState, vm: KinViewModel, astronomy: AstronomySnapshot, projection: SkyProjection, clock: SceneFrameClock) {
    val tab = state.almanac.subTab
    val edge = LocalShellSpace.current.edge
    val isReduced = LocalReducedMotion.current
    val pager = rememberPagerState(tab.ordinal) { AlmanacTab.entries.size }
    suspend fun leafTo(page: Int) = if (isReduced) pager.scrollToPage(page) else pager.animateScrollToPage(page, animationSpec = Leafing)
    // Sent here from elsewhere. A finger that is leafing already is not held back.
    LaunchedEffect(tab) { if (pager.targetPage != tab.ordinal && !pager.isScrollInProgress) leafTo(tab.ordinal) }
    // A part is only read once its page is there: what comes in then would make the way to it stutter.
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage.takeIf { it == pager.targetPage && abs(pager.currentPageOffsetFraction) < 0.012f } }
            .filterNotNull().distinctUntilChanged().drop(1).map { AlmanacTab.entries[it] }
            .collect { if (it != vm.state.value.almanac.subTab) vm.selectAlmanacTab(it) }
    }
    // The page beside the open one is made ready once this one has arrived, so that the first pull sideways finds it there.
    var hasArrived by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(900)
        hasArrived = true
    }
    val room = rememberPeopleRoom()
    val scope = rememberCoroutineScope()

    CompositionLocalProvider(LocalShelfWish provides remember { mutableStateOf<PageKind?>(null) }) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().stepsAside(room), Arrangement.spacedBy(8.dp)) {
                LivingGlassTabs(
                    almanacTitles, tab.ordinal, { scope.launch { leafTo(it) } }, Modifier.padding(start = 8.dp, top = 4.dp),
                    at = { pager.currentPage + pager.currentPageOffsetFraction },
                )
                HorizontalPager(
                    pager, Modifier.overTheEdges(edge).weight(1f), beyondViewportPageCount = if (hasArrived) 1 else 0, key = { AlmanacTab.entries[it] },
                    flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Leafing, snapPositionalThreshold = 0.34f),
                ) { page ->
                    HearsBack(page == tab.ordinal) {
                        Box(Modifier.fillMaxSize().padding(horizontal = edge)) {
                            when (AlmanacTab.entries[page]) {
                                AlmanacTab.DAYS -> DaysTab(state, vm, astronomy, projection, clock)
                                AlmanacTab.PAGES -> PagesTab(state, vm)
                                AlmanacTab.MEMORIES -> MemoryTab(state, vm)
                                AlmanacTab.PEOPLE -> PeopleTab(state, vm, room)
                            }
                        }
                    }
                }
            }
            PersonOver(room, state, vm, Modifier.overTheEdges(edge))
        }
    }
    state.almanac.activeCreation?.let { file ->
        val relay = dev.kinbridge.KinBridgeApp.from(androidx.compose.ui.platform.LocalContext.current).container.relayClient
        FileReaderSheet(file, vm::closeCreation) { path ->
            val (mime, bytes) = relay.getBytes("creations/file", mapOf("path" to path), CreationAssetLimit)
            if (mime == "application/json") {
                val preview = dev.kinbridge.ui.payload(bytes.decodeToString()).parsePreview(path)
                if (preview.content.isEmpty()) mime to bytes
                else preview.mime.substringBefore(';') to if (preview.base64)
                    java.util.Base64.getMimeDecoder().decode(preview.content.substringAfter("base64,"))
                else preview.content.toByteArray()
            } else mime to bytes
        }
    }
}

/** The parts beside the open one are there already, but the back gesture is not for them. */
@Composable
private fun HearsBack(isHere: Boolean, content: @Composable () -> Unit) {
    val owner = LocalOnBackPressedDispatcherOwner.current ?: return content()
    val nobody = remember(owner) {
        object : OnBackPressedDispatcherOwner {
            override val lifecycle get() = owner.lifecycle
            override val onBackPressedDispatcher = OnBackPressedDispatcher()
        }
    }
    CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides if (isHere) owner else nobody, content = content)
}
