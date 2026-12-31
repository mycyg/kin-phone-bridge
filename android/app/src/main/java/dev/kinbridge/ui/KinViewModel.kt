package dev.kinbridge.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewModelScope
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.data.local.*
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.data.LocationMode
import dev.kinbridge.network.*
import dev.kinbridge.service.*
import dev.kinbridge.telemetry.TelemetryWorker
import dev.kinbridge.ui.actions.*
import dev.kinbridge.ui.screens.almanac.days.Struck
import dev.kinbridge.ui.screens.almanac.days.asMeant
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.Words.Doing
import dev.kinbridge.ui.theme.*
import dev.kinbridge.widget.WidgetUpdater
import kotlinx.collections.immutable.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

private val whisperObject = Regex("""\{(?=\s*(?:"|$))""")
private val whisperFence = Regex("""`{3}|`{1,2}$""")
private val privateNoteKey = Regex(""""private_note"\s*:""")
private val whisperField = Regex(""""private_note|"bubbles"\s*:|"action"\s*:\s*"(?:send|reply|silent)""")

// ReplyStream returns cumulative text. Keep prose visible even before a split fence or object.
internal fun unwrapWhisperReply(text: String, final: Boolean): String {
    val start = whisperObject.find(text)?.range?.first ?: text.length
    val fence = whisperFence.find(text)?.range?.first ?: text.length
    val cut = minOf(start, fence)
    if (cut == text.length) return text
    if (!final) return text.take(cut).ifBlank { "" }
    if (start == text.length) {
        return if ("```json".startsWith(text.substring(fence).trimEnd(), ignoreCase = true)) "" else text
    }

    // A terminal frame can truncate even the first key, or follow an ordinary JSON example.
    val end = text.lastIndexOf('}')
    if (end < start) return ""
    val reply = try {
        Json.parseToJsonElement(text.substring(start, end + 1)).jsonObject
    } catch (_: IllegalArgumentException) {
        return if (whisperField.containsMatchIn(text)) "" else text
    }
    val action = (reply["action"] as? JsonPrimitive)?.content
    val isReply = action in listOf("send", "reply", "silent") && "bubbles" in reply
    if ("private_note" !in reply && !isReply) {
        return if (privateNoteKey.containsMatchIn(text) || whisperObject.find(text, end + 1) != null) "" else text
    }
    if (action == "silent") return ""
    val bubbles = reply["bubbles"] as? JsonArray ?: return ""
    return bubbles.mapNotNull { bubble ->
        val value = (if (bubble is JsonObject) bubble["text"] else bubble) as? JsonPrimitive
        value?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
    }.joinToString("\n\n")
}

class KinViewModel(application: Application) : AndroidViewModel(application) {
    private val app = KinBridgeApp.from(application)
    private val container = app.container
    private val prefs = container.prefs
    private val db = container.database
    private val monitor = container.connectivityMonitor
    private val bridge = container.bridgeClient
    private val relay = container.relayClient
    private val sync = container.twoTierSyncManager
    private val outbox = container.outboxProcessor
    private val refs = container.sensitiveRefResolver
    val scenePlateManager = ScenePlateManager(
        RelayPlateFetcher(app, prefs, db.scenePlateCacheDao(), monitor, relay, viewModelScope), viewModelScope)
    val companionState = CompanionStateHolder.state
    private val mutable = LayeredState(KinUiState(settings = readSettings(SettingsState()), error = prefs.keystoreError))
    val state = mutable.state
    private val current get() = mutable.value
    private val studio get() = current.studio
    private val foreground = MutableStateFlow(false)
    private val notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val feedback = notices.asSharedFlow()
    @Volatile private var calendarCache: JsonObject? = null
    private var ticker: Job? = null
    private var roomPoll: Job? = null
    private var shutter: Job? = null
    private var chat: Job? = null
    private fun attachments() = Attachments(viewModelScope, app.contentResolver, app.cacheDir, relay) {
        db.chatMessageDao().activeSession() ?: current.dialogue.session?.raw
            ?: payload(relay.getJson("app/chat/history", mapOf("limit" to "1"))).str("sessionId")
    }
    internal val chatFiles = attachments()
    internal val studioFiles = attachments()
    internal val liveReply = container.transport.streaming.asStateFlow()
    internal var chatId: String? = null
        private set

    private val host = object : Host {
        override suspend fun send(ask: Ask) = post(ask)
        override suspend fun read(ask: Ask) = reading(ask)
    }
    private val deeds = Deeds(container.scope, mutable, host, OutboxKeep(outbox)) { notices.tryEmit(it) }
    private val desk = object : StudioDesk, TalkDesk {
        override val state get() = current
        override fun act(deed: Deed) = deeds.act(deed)
        override fun later(deed: Deed, say: String, onTheSpot: Boolean) = deeds.later(deed, say, onTheSpot)
        override fun read(ask: Ask) = load(ask)
        override suspend fun ask(ask: Ask) = if (ask.body == null) payload(relay.getJson(ask.route, ask.query)) else post(ask)
        override fun change(change: (KinUiState) -> KinUiState) = mutable.update(change)
        override fun refuse(text: String) = error(text)
        override fun launch(doing: Doing, block: suspend () -> Unit) = runAction(doing) { block() }
        override fun write(kind: String, ask: Ask, done: suspend () -> Unit) = runAction(Doing.SEND) {
            val request = outbox.enqueueAndSend(kind, ask.route, ask.body.toString())
            if (db.outboxDao().get(request) == null) done()
        }
        override fun openTask(id: String?) = selectTask(id)
        override fun lookAgain(id: String) { if (watching(id)) restartRoomPoll() }
        override fun tell(id: String, text: String, to: Ref?, nod: Boolean) = this@KinViewModel.tell(id, text, to, nod)
        override suspend fun locate(turn: ChatTurnUi) = whereIs(turn)
    }

    // What the pages do, each in its own file.
    val now = NowActions(desk)
    val talk = TalkActions(desk)
    val days = DayActions(desk)
    fun unlogCycle(cycle: Cycle, day: LocalDate) {
        val months = listOf(current.almanac.selectedDate, day).map { YearMonth.from(it) }.distinct()
        desk.later(Deed(cycle.about, DayRequests.unlogCycle(cycle.ref.raw, day),
            months.map { DayRequests.month(it, desk.zone) }) { state ->
            state.copy(days = state.days.asMeant(setOf(Struck.nameOf(cycle.ref, day))))
        }, "已移除")
    }
    val shelf = ShelfActions(desk)
    val memories = MemoryActions(desk)
    val people = PeopleActions(desk)
    val tasks = StudioActions(desk)
    val house = HouseActions(desk)

    /** 撤销: false when it had already left. */
    fun takeBack(offer: Offer): Boolean = deeds.takeBack(offer.id)
    /** What can still be taken back leaves now; the view model does it itself for its own pages. */
    fun leavePage() = deeds.pageLeft()
    // Turning the phone round is not leaving: only the whole app counts.
    private val watch = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = deeds.appBack()
        override fun onStop(owner: LifecycleOwner) = deeds.appLeft()
    }

    private fun dialogue(change: DialogueState.() -> DialogueState) = mutable.update { it.copy(dialogue = it.dialogue.change()) }
    private fun work(change: StudioState.() -> StudioState) = mutable.update { it.copy(studio = it.studio.change()) }
    private fun settings(change: SettingsState.() -> SettingsState) = mutable.update { it.copy(settings = it.settings.change()) }
    private fun pages(change: AlmanacState.() -> AlmanacState) = mutable.update { it.copy(almanac = it.almanac.change()) }
    private fun error(message: String?) = mutable.update { it.copy(error = message) }
    fun clearError() = error(null)
    fun locationMissing() { notices.tryEmit("没找到当前位置，再试一次") }
    fun microphoneDenied() { notices.tryEmit("请允许录音后再试") }

    private fun runAction(doing: Doing = Doing.ACT, block: suspend () -> Unit) = viewModelScope.launch {
        networkResult { block() }.onFailure { error((it as? Said)?.message ?: Words.sayError(it, doing)) }
    }

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(watch)
        if (!prefs.hasChosenFontPack) viewModelScope.launch {
            monitor.state.first { it.linkState == LinkState.ONLINE && prefs.isConfigured() }
            if (!prefs.hasChosenFontPack) {
                val pack = networkResult { computerFont() }.getOrNull()
                if (pack != null && !prefs.hasChosenFontPack) chooseFontPack(pack)
            }
        }
        viewModelScope.launch {
            monitor.state.collect { net -> mutable.update { it.copy(connectivity = net) } }
        }
        for (key in listOf("presence", "ambient", "calendar7d", "pagesPreview", "studioActive", "studioRoomTails")) {
            viewModelScope.launch {
                db.snapshotDao().observe(key).filterNotNull().distinctUntilChanged().collect { read(key, it.jsonPayload) }
            }
        }
        viewModelScope.launch {
            db.outboxDao().observe().collect { items ->
                val failures = items.filter { it.status in setOf("FAILED", "CONFLICT") }.toImmutableList()
                dialogue { copy(outboxFailures = failures) }
                restoreConflict(failures)
            }
        }
        viewModelScope.launch {
            db.voicePendingDao().observe().collect { rows -> dialogue { copy(voicePendingList = rows.toImmutableList()) } }
        }
        viewModelScope.launch {
            VoiceSessionService.isRecording.collect { recording -> dialogue { copy(voiceRecording = recording) } }
        }
        viewModelScope.launch {
            StudioWatchService.isWatching.collect { watching -> work { copy(watchServiceActive = watching) } }
        }
        viewModelScope.launch {
            foreground.collectLatest { active ->
                if (!active) return@collectLatest
                combine(db.chatMessageDao().observe(), liveReply.map { it?.requestId }.distinctUntilChanged()) { rows, id ->
                    rows.filterNot { id != null && it.status == "STREAMING_PARTIAL" && it.clientRequestId == id } to id
                }.distinctUntilChanged().collectLatest { (rows, id) -> renderDialogue(rows, id) }
            }
        }
    }

    fun onForeground() {
        if (foreground.value) return
        foreground.value = true
        updateViewing()
        settings { readSettings(this) }
        ticker = viewModelScope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                val thinks = current.presence.nextThinks
                if (thinks.isNotEmpty()) {
                    val updated = computeNextThinkItems(thinks.associate { it.kind to it.targetMs.toString() }, now)
                    mutable.update { it.copy(presence = it.presence.copy(nextThinks = updated)) }
                }
                delay(1_000)
            }
        }
        viewModelScope.launch {
            kotlinx.coroutines.android.awaitFrame()
            if (!foreground.value) return@launch
            restartRoomPoll()
            refreshTab()
            relay.pendingOperations().forEach { (key, id) ->
                val route = key.substringBefore('|')
                if (route == "impressions/refresh") {
                    refreshImpressions(key.substringAfterLast('|'), key to id)
                } else runAction(Doing.READ) {
                    val result = relay.resumeOperation(key, id)
                    when (route) {
                        "health/check" -> mutable.update(understood("health", result))
                        "traits/consolidate" -> fetch(ShelfRequests.traits)
                        "wechat-archive/sync" -> { memories.refreshWeChat(); fetch(MemoryRequests.wechatStatus) }
                        else -> mutable.update(understood(route, result))
                    }
                }
            }
        }
    }

    fun onBackground() {
        foreground.value = false
        updateViewing()
        roomPoll?.cancel()
        ticker?.cancel()
        leaveShutter()
        refs.clear()
        dialogue { copy(messages = persistentListOf(), streamingText = "", doing = null, provenanceSheet = null, recalled = null) }
    }

    override fun onCleared() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(watch)
        onBackground()
        deeds.appLeft()
        chatFiles.clear()
        studioFiles.clear()
        scenePlateManager.clear()
        super.onCleared()
    }

    fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            leaveShutter()
            selectTab(KinTab.PRESENCE)
            talk(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            val uri = androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            uri?.takeIf { it.scheme == "content" }?.let { chatFiles.pick(it) }
            return
        }
        val target = intent?.getStringExtra(EXTRA_OPEN_TAB)?.lowercase() ?: return
        leaveShutter()
        closeProvenance()
        dialogue { copy(detent = DialogueDetent.PEEK, voiceActive = false) }
        when (target) {
            "presence", "voice", "dialogue" -> {
                selectTab(KinTab.PRESENCE)
                dialogue { copy(voiceActive = target == "voice",
                    detent = if (target == "presence") DialogueDetent.PEEK else DialogueDetent.FULL) }
            }
            "studio" -> {
                selectTask(intent.getStringExtra(EXTRA_STUDIO_TASK_ID)?.takeUnless { it.isBlank() })
                selectTab(KinTab.STUDIO)
            }
            else -> return
        }
        updateViewing()
    }

    fun selectTab(tab: KinTab) {
        if (current.selectedTab == tab) return
        leavePage()
        if (current.selectedTab == KinTab.STUDIO && studio.selectedTaskId != null) selectTask(null)
        scrubOrbit(null)
        mutable.update { it.copy(selectedTab = tab) }
        restartRoomPoll()
        refreshTab()
    }

    /** Opens a page of 设置, or with null its list, from wherever one is. */
    fun selectHousePage(page: HousePage?) {
        if (current.housePage != page) leavePage()
        mutable.update { it.copy(housePage = page) }
    }

    /** The same from another page. */
    fun openHouse(page: HousePage? = null) {
        selectHousePage(page)
        selectTab(KinTab.SETTINGS)
    }

    /** What an answer does to the state. */
    private fun understood(route: String, json: JsonObject, told: Map<String, String> = emptyMap()): (KinUiState) -> KinUiState {
        if (route == "calendar7d") calendarCache = json
        val now = System.currentTimeMillis()
        return { if (it.hasMovedOn(route, told)) it else it.withSection(route, json, now, told) }
    }
    /** An answer is taken apart and put into words where no frame waits for it. */
    private suspend fun read(route: String, answer: String) = withContext(Dispatchers.Default) { mutable.update(understood(route, payload(answer))) }
    private suspend fun reading(ask: Ask): (KinUiState) -> KinUiState {
        val json = when {
            ask.body != null -> post(ask)
            ask == HouseRequests.channels -> {
                val channels = payload(relay.getJson(ask.route))
                val available = networkResult { payload(relay.getJson("hear")) }.getOrNull()
                if (available == null) channels else channels + buildJsonObject { put("voiceStatus", available) }
            }
            ask.route in setOf("creations/file", "work/file") -> payload(relay.getPreview(ask.route, ask.query))
            else -> payload(relay.getJson(ask.route, if (ask == StudioRequests.list) StudioRequests.list(current.work.upTo).query else ask.query))
        }
        return understood(ask.route, json, ask.told)
    }
    /** An answer about another task than the one that is open now, or about her memories once nobody is looking at them any more. */
    private fun KinUiState.hasMovedOn(route: String, query: Map<String, String>) = when {
        studio.roomTainted && route in setOf("work/output", "work/file", "steward/goal", "steward/checkpoints", "skills/recipes") -> true
        route == "memories/events" || route == "wechat-archive/events" -> !memories.matchesList(route, query)
        route == "memories/event" -> memory.threads.none { it.ref.raw == query["id"] }
        route == "wechat-archive/event" -> memory.wechat.none { it.ref.raw == query["eventId"] }
        route == "chat/provenance" -> !foreground.value || dialogue.shutterActive
        route.startsWith("work/") || route.startsWith("steward/") || route == "skills/recipes" -> (query["id"] ?: query["workId"]) != studio.selectedTaskId
        else -> false
    }

    private suspend fun fetch(ask: Ask) {
        val change = reading(ask)
        withContext(Dispatchers.Default) { mutable.update(change) }
    }
    private fun load(ask: Ask) = viewModelScope.launch {
        networkResult { fetch(ask) }.onFailure {
            error((it as? Said)?.message ?: Words.sayError(it, Doing.READ))
            // A reader joins its own job, independently of errors on other panels.
            cancel("Read failed", it)
        }
    }
    private fun load(vararg routes: String) = routes.forEach { load(reads(it)) }

    private fun refreshTab() {
        if (!foreground.value || !prefs.isConfigured()) return
        when (current.selectedTab) {
            KinTab.PRESENCE -> {
                load("home", "rhythm", "ambient", "owner-state")
                selectDate(LocalDate.now(), ahead = true)
            }
            KinTab.ALMANAC -> when (current.almanac.subTab) {
                AlmanacTab.DAYS -> selectDate(current.almanac.selectedDate)
                AlmanacTab.PAGES -> {
                    load("creations", "memes", "letters", "dreams", "window-notes", "traits")
                    load(ShelfRequests.diary(limit = 30))
                    runAction(Doing.READ) {
                        // The old list keeps whichever comes last, so the fuller answer follows the live one.
                        val live = networkResult { fetch(ShelfRequests.outing) }
                        try { fetch(ShelfRequests.explore) } catch (e: RelayException.HttpError) { if (e.code != 404 || live.isFailure) throw e }
                    }
                }
                AlmanacTab.MEMORIES -> mutable.update { it.copy(memory = it.memory.copy(refresh = it.memory.refresh + 1)) }
                AlmanacTab.PEOPLE -> {
                    // The cards come after the people they belong to: the old page adds a stranger for each card it has no person for.
                    runAction(Doing.READ) {
                        fetch(PeopleRequests.people)
                        fetch(PeopleRequests.impressions)
                    }
                    load(PeopleRequests.contact)
                }
            }
            KinTab.STUDIO -> {
                load(StudioRequests.list)
                load(StudioRequests.quotas)
                load(StudioRequests.crew)
                studio.selectedTaskId?.let(::loadRoomExtras)
            }
            KinTab.SETTINGS -> {
                load("weather/config", "traits")
                house.readHouse()
            }
        }
    }

    fun refresh() = runAction(Doing.READ) {
        val status = bridge.fetchAppStatus().getOrThrow()
        monitor.updateFromAppStatus(status)
        sync.syncHotScreen(force = true).getOrThrow()
        if (status.macOnline) {
            refreshTab()
            sync.reconcileChatSince().getOrThrow()
            outbox.flushPending()
        }
    }

    fun selectAlmanacTab(tab: AlmanacTab) {
        if (current.almanac.subTab != tab) leavePage()
        pages { copy(subTab = tab) }
        if (current.selectedTab == KinTab.ALMANAC) refreshTab()
    }

    fun selectDate(date: LocalDate) = selectDate(date, ahead = false)
    /** Reads the day and the month around it, or, on the first page, today and the week to come. */
    private fun selectDate(date: LocalDate, ahead: Boolean) {
        if (current.almanac.selectedDate != date) {
            pages { copy(selectedDate = date, dayTimeline = DayTimelineState(date), marks = persistentListOf(),
                reminders = persistentListOf(), routines = persistentListOf(), cycles = persistentListOf()) }
            calendarCache?.let { mutable.update(understood("calendar7d", it)) }
        }
        if (!prefs.isConfigured()) return
        load(DayRequests.story(date))
        if (ahead) days.readAhead() else days.read(YearMonth.from(date))
    }

    fun scrubOrbit(hour: Float?) = mutable.update {
        it.copy(presence = it.presence.copy(dayTimeline = it.presence.dayTimeline.copy(scrubHour = hour)))
    }

    internal suspend fun sleepHistory(): Pair<String?, List<TidyItem>> {
        val last = payload(relay.getJson("memory/sleep/last"))
        val archive = payload(relay.getJson("memory/sleep/archive"))
        return last.sleepSummary() to archive.sleepArchive(ZoneId.systemDefault())
    }

    fun closeCreation() = pages { copy(activeCreation = null) }
    fun closeWorkFile() = work { copy(filePreview = null) }
    fun clearSpeech() = dialogue { copy(speech = null) }
    fun releaseManualWeatherPin() {
        scrubOrbit(null)
        saveSettings(current.settings.copy(followWeather = true, manualHour = null))
    }
    fun refreshPermissions() = settings { copy(permissions = KeepAlivePermissions.check(app)) }

    // The old pages still call these; each goes with its page.
    fun optOutOwnerStateToday(enabled: Boolean) = now.notToday(enabled)
    fun correctOwnerState(axis: String, band: String, note: String = "") =
        now.correct(OwnerAxisName.valueOf(axis.uppercase()), OwnerBand.valueOf(band.uppercase()), note)
    fun clearOwnerCorrection(axis: String? = null) = now.takeBack(axis?.let { OwnerAxisName.valueOf(it.uppercase()) })
    fun skipNextRoutine(id: String, skip: Boolean) {
        current.days.routines.find { it.ref.raw == id.substringBefore('@') }?.let { days.skip(it, skip) } ?: error(Words.changed)
    }
    fun archiveDesires(ids: List<String>) = ids.forEach { days.letGo(Ref(it)) }
    fun saveRecipe(taskId: String) {
        if (studio.roomTainted || studio.tasks.none { it.id == taskId && !it.tainted }) return
        val recipe = current.work.room?.takeIf { it.task.raw == taskId }?.recipes?.firstOrNull { it.ready } ?: return error(Words.changed)
        task(taskId)?.let { tasks.keepRecipe(it, recipe) }
    }
    fun setHealthFreeze(untilIso: String?) = if (untilIso == null) house.wake() else house.rest(epochMillis(untilIso))
    fun deleteVoicePending(id: String) = runAction {
        val dao = db.voicePendingDao()
        val row = dao.get(id) ?: return@runAction
        withContext(Dispatchers.IO) {
            val file = File(row.filePath)
            if (file.exists() && !file.delete()) throw IllegalStateException("录音删除失败")
        }
        dao.delete(row)
    }

    fun openCreation(path: String) = load(reads("creations/file", "path" to path))
    fun recall(query: String) = memories.search(query)

    internal suspend fun opinion(ask: Ask): JsonObject {
        val active = db.chatMessageDao().activeSession() ?: current.dialogue.session?.raw
        if (active == null || active != ask.told["sessionId"]) throw Said("已经换了对话")
        return post(ask)
    }

    private suspend fun post(ask: Ask): JsonObject {
        val result = payload(relay.postJson(ask.route, (ask.body ?: emptyObject).toString()))
        // Some refusals come with a friendly number.
        if (result.str("ok", "success") == "false" || result["error"] is JsonPrimitive && result.str("error") != null)
            throw RelayException.HttpError(400, result.toString())
        // What was forgotten must not live on in the words it was kept in for this screen.
        if (ask.told["action"] == "delete" && ask.route in setOf("chat/message-memory", "memories/action")) refs.clear()
        return result
    }

    fun addProgress(event: WeChatEvent, note: String, done: () -> Unit) = runAction(Doing.SEND) {
        try {
            if (event.revision == null) throw RelayException.Conflict("{}")
            post(MemoryRequests.progress(event, note))
            done()
        } catch (_: RelayException.Conflict) {
            throw Said("这件事有新进展，看过再补一句")
        } finally {
            memories.readWeChatEvent(event.ref)
        }
    }

    fun resumeWork(task: WorkTask) = roomAction(StudioRequests.resume(task))

    fun refreshImpressions(personId: String) = refreshImpressions(personId, null)

    private fun refreshImpressions(personId: String, pending: Pair<String, String>?) {
        val status = current.almanac.impressionRefresh[personId] ?: ImpressionRefreshUi()
        if (status.running) return
        fun record(next: ImpressionRefreshUi) = pages {
            copy(impressionRefresh = (impressionRefresh + (personId to next)).toImmutableMap())
        }
        record(status.copy(running = true, failedReason = null, message = null, summary = null))
        viewModelScope.launch {
            val response = networkResult {
                if (pending != null) return@networkResult relay.resumeOperation(pending.first, pending.second)
                val ask = PeopleRequests.refresh(personId.takeIf(String::isNotBlank)?.let(::Ref))
                payload(relay.postJson(ask.route, ask.body.toString())).ifEmpty { throw IOException("Empty answer to impressions/refresh") }
            }.getOrElse {
                val msg = if (it.isStillAtIt()) Words.stillAtIt else Words.sayError(it)
                record(status.copy(running = false, failedReason = msg, message = msg))
                return@launch
            }
            response.applyImpressionRefresh(personId, ::record) { fetch(PeopleRequests.impressions) }
        }
    }

    fun resolveImpressionSuggestion(personId: String, itemId: String, suggestionId: String, accept: Boolean) {
        val known = current.people.impressions[personId]?.items?.find { it.ref.raw == itemId } ?: return error(Words.changed)
        people.answerSuggestion(Ref(personId), known, accept)
    }

    fun correct(id: String, text: String) { current.memory.found.find { it.ref.raw == id }?.let { memories.correct(it, text) } ?: error(Words.changed) }
    private var olderDiary: Job? = null
    fun loadOlderDiary() {
        val cursor = current.shelf.diaryCursor ?: return
        if (olderDiary?.isActive != true) olderDiary = load(ShelfRequests.diary(limit = 30, cursor = cursor))
    }

    fun replyDiary(id: String, text: String) { shelf.answerDiary(Ref(id), text) }
    fun openLetter(id: String) = shelf.open(Ref(id))

    private fun updateViewing() {
        AlertNotifications.viewing(prefs, when {
            !foreground.value -> null
            current.dialogue.detent != DialogueDetent.PEEK -> "dialogue"
            current.selectedTab == KinTab.STUDIO -> studio.selectedTaskId ?: "studio"
            current.selectedTab == KinTab.PRESENCE -> "presence"
            else -> null
        })
    }
    fun setDetent(detent: DialogueDetent) {
        dialogue { atDetent(detent) }
        updateViewing()
    }

    /** Opens the conversation. [about] goes along with the first words; sent as it is, it is the message. */
    fun talk(about: String? = null) {
        if (about != null) leaveShutter()
        dialogue { copy(detent = if (detent == DialogueDetent.PEEK) DialogueDetent.HALF else detent, broughtUp = about) }
        updateViewing()
    }
    fun taken() = dialogue { copy(broughtUp = null) }

    private suspend fun renderDialogue(rows: List<ChatMessageEntity>, liveId: String?) {
        val keys = rows.asSequence().map { it.text }
            .flatMap { KIN_REF_REGEX.findAll(it).map { match -> match.value } }.distinct().toList()
        fun display(values: Map<String, String>) {
            if (!foreground.value) return
            val messages = rows.map { it.turn(displayText(it.text, values)) }.withLiveReply(liveId).toImmutableList()
            dialogue { copy(messages = messages, session = rows.lastOrNull { it.sessionId != null }?.sessionId?.let(::Ref) ?: session) }
        }
        display(emptyMap())
        if (keys.isNotEmpty()) networkResult { refs.resolveAll(keys) }.onSuccess { display(it) }
    }

    /** Older rows were written down without their address: then this one turn is read once more. */
    private suspend fun whereIs(turn: ChatTurnUi): TurnAddress? {
        fun address(message: String?, session: String?) =
            message?.let { TurnAddress(Ref(session ?: current.dialogue.session?.raw ?: return null), Ref(it)) }
        address(turn.message?.raw, turn.session?.raw)?.let { return it }
        val seq = turn.sessionSeq ?: return null
        sync.loadOlderChatHistory(seq + 1, limit = 1).getOrThrow()
        return db.chatMessageDao().at(seq, turn.role, turn.session?.raw ?: db.chatMessageDao().activeSession())?.let { address(it.messageId, it.sessionId) }
    }

    /** Says something, or, with [replyTo], answers one thing that was said. */
    fun sendMessage(text: String, replyTo: ChatTurnUi? = null, attachDraft: Boolean = false) {
        val files = if (attachDraft) chatFiles.ready else emptyList()
        if (text.isBlank() && files.isEmpty()) return
        if (current.dialogue.shutterActive) {
            sendWhisper(text)
            return
        }
        if (chat?.isActive == true || attachDraft && chatFiles.blocked) return
        val id = UUID.randomUUID().toString()
        chatId = id
        dialogue { copy(sending = true) }
        chat = runAction(Doing.SEND) {
            try {
                val active = if (files.isEmpty()) null else db.chatMessageDao().activeSession() ?: current.dialogue.session?.raw
                if (active != null && files.any { it.session != active }) throw Said("对话变了，重新选一下附件")
                val ask = TalkRequests.say(text, replyTo?.sessionSeq, files)
                files.forEach(chatFiles::remove)
                outbox.enqueueAndSend("CHAT_SEND", ask.route, ask.body.toString(), existingRequestId = id)
                if (db.outboxDao().get(id) == null) sync.reconcileChatSince()
            } finally {
                chatId = null
                dialogue { copy(sending = false) }
            }
        }
    }

    fun abortChat() {
        if (current.dialogue.shutterActive) {
            shutter?.cancel()
            shutter = null
            dialogue { copy(shutterStreaming = "", shutterSending = false) }
            return
        }
        val id = container.transport.streaming.value?.requestId ?: chatId ?: return
        runAction { post(sends("app/chat/abort") { put("clientRequestId", id) }) }
    }

    fun retryOutbox(requestId: String) = runAction {
        val failed = db.outboxDao().get(requestId) ?: return@runAction
        if (failed.status == "CONFLICT" && failed.endpoint == "work/tell") {
            selectTask(payload(failed.payloadJson).str("id", "taskId"))
            selectTab(KinTab.STUDIO)
            restoreConflict(listOf(failed))
            return@runAction
        }
        if (failed.status == "CONFLICT") {
            refreshTab()
            error(Words.changed)
            return@runAction
        }
        outbox.retryItem(requestId)
        if (db.outboxDao().get(requestId) == null) {
            if (failed.kind == "WORK_TELL") {
                val body = payload(failed.payloadJson)
                if (studio.selectedTaskId == body.str("id") && studio.roomDraft == body.str("text", "message")) editRoomDraft("")
            }
            if (failed.kind == "CHAT_SEND") sync.reconcileChatSince().getOrThrow()
            refreshTab()
        }
    }

    fun loadOlderChat() {
        val d = current.dialogue
        if (d.loadingOlder || !d.hasMoreOlder || d.shutterActive) return
        val before = d.messages.mapNotNull { it.sessionSeq }.minOrNull() ?: return
        dialogue { copy(loadingOlder = true) }
        runAction(Doing.READ) {
            try {
                val count = sync.loadOlderChatHistory(before).getOrThrow()
                dialogue { copy(hasMoreOlder = count > 0) }
            } finally { dialogue { copy(loadingOlder = false) } }
        }
    }

    fun toggleMood() = dialogue { copy(includeMood = !includeMood) }

    fun openShutter() {
        if (!foreground.value) return
        if (current.dialogue.voiceRecording) recordVoice(false)
        dialogue { copy(shutterActive = true, detent = DialogueDetent.FULL, voiceActive = false, provenanceSheet = null, recalled = null) }
    }

    fun sendWhisper(text: String) {
        if (!current.dialogue.shutterActive || text.isBlank()) return
        if (!foreground.value || shutter?.isActive == true) return
        val sent = TalkRequests.whisperText(text.trim())
        val ask = TalkRequests.whisper(sent, current.dialogue.shutterMessages, current.dialogue.includeMood)
        dialogue { copy(shutterSending = true, shutterMessages = (shutterMessages + ShutterTurnUi("user", sent)).toImmutableList()) }
        shutter = runAction(Doing.SEND) {
            val reply = ReplyStream()
            try {
                relay.streamNdjson(ask.route, ask.body.toString(), ephemeral = true).firstOrNull { line ->
                    val wire = unwrapWhisperReply(reply.accept(line), final = false)
                    dialogue { copy(shutterStreaming = displayText(wire, emptyMap())) }
                    reply.completed
                }
                val wire = unwrapWhisperReply(reply.finish(), final = true)
                val keys = KIN_REF_REGEX.findAll(wire).map { it.value }.toList()
                val values = networkResult { refs.resolveAll(keys) }.getOrDefault(emptyMap())
                currentCoroutineContext().ensureActive()
                if (wire.isNotBlank()) dialogue {
                    copy(shutterMessages = (shutterMessages + ShutterTurnUi("assistant", displayText(wire, values), wire)).toImmutableList())
                }
            } finally { if (shutter == currentCoroutineContext()[Job]) dialogue { copy(shutterStreaming = "", shutterSending = false) } }
        }
    }

    fun closeShutter() = leaveShutter(clear = true)

    private fun leaveShutter(clear: Boolean = false) {
        shutter?.cancel()
        shutter = null
        if (current.dialogue.shutterActive) refs.clear()
        dialogue { leaveWhisper(clear) }
    }

    fun showProvenance(seq: Long) { turn(seq)?.let(talk::recalled) }
    fun closeProvenance() = dialogue { copy(provenanceSheet = null, recalled = null) }
    fun excludeSource(seq: Long, sourceId: String) {
        val seen = current.dialogue.recalled?.takeIf { it.turn == seq }?.memories?.find { it.memory.ref.raw == sourceId } ?: return error(Words.changed)
        talk.leaveOut(seen)
    }
    fun deleteMessageMemory(seq: Long) {
        turn(seq)?.let(talk::forget)
        closeProvenance()
    }
    private fun turn(seq: Long) = current.dialogue.messages.find { it.sessionSeq == seq }

    fun setVoiceActive(active: Boolean) {
        if (active) leaveShutter()
        dialogue { copy(voiceActive = active) }
    }

    fun recordVoice(start: Boolean) {
        if (start && current.dialogue.shutterActive) return
        val intent = Intent(app, VoiceSessionService::class.java)
        if (start) ContextCompat.startForegroundService(app, intent.setAction(VoiceSessionService.ACTION_START))
        else app.stopService(intent)
    }

    fun clearTranscript() = dialogue { copy(voiceTranscript = null) }

    fun hear(id: String) = runAction {
        if (current.dialogue.shutterActive) return@runAction
        val dao = db.voicePendingDao()
        val recording = dao.get(id) ?: return@runAction
        val file = File(recording.filePath)
        val response = payload(relay.uploadBinary("hear", file, "audio/mp4", id))
        val transcript = response.str("text", "transcript", "result") ?: throw Said("没听清，再说一次")
        dialogue { copy(voiceTranscript = transcript) }
        dao.delete(recording)
        withContext(Dispatchers.IO) { file.delete() }
    }

    /** Reads [text] out; [tone] tries another voice than the one she has. */
    fun speak(text: String, tone: VoiceTone? = null) = runAction {
        synthesize(text, tone)?.let(::playSpeech)
    }

    internal suspend fun synthesize(text: String, tone: VoiceTone? = null): FilePreviewUi? {
        if (current.dialogue.shutterActive) return null
        val ask = TalkRequests.speak(text, tone?.let(HouseRequests::tone))
        return networkResult { payload(relay.getPreview(ask.route, emptyMap(), ask.body.toString())).parsePreview("speech") }
            .onFailure { error(Words.sayError(it, Doing.ACT)) }.getOrNull()
    }

    internal fun playSpeech(audio: FilePreviewUi) {
        dialogue { if (shutterActive) this else copy(speech = audio) }
    }

    private fun loadRoomExtras(id: String) {
        // What a confidential task aims at and how it went stays on the computer.
        if (task(id)?.confidential == true) return
        val task = Ref(id)
        listOf(StudioRequests.points(task), StudioRequests.recipes(task), StudioRequests.goal(task)).forEach { load(it) }
    }

    fun selectTask(id: String?) {
        if (studio.selectedTaskId == id) return
        leavePage()
        val task = studio.tasks.find { it.id == id }
        val approvals = studio.pendingApprovals.filter { it.taskId == id }.ifEmpty { task?.approvals.orEmpty() }
        work {
            StudioState(tasks = tasks, selectedTaskId = id, roomTainted = task?.tainted == true, generation = task?.generation, seatRev = task?.seatRev,
                pendingApprovals = if (id == null) tasks.flatMap { it.approvals }.toImmutableList() else approvals.toImmutableList(),
                pendingQuestions = task?.questions ?: persistentListOf(), quotas = quotas,
                launchDraft = launchDraft, watchServiceActive = watchServiceActive)
        }
        restoreConflict(current.dialogue.outboxFailures)
        if (id != null) runAction(Doing.READ) {
            val tail = db.snapshotDao().get("studioRoomTails")
            if (id != studio.selectedTaskId) return@runAction
            if (tail != null) read("studioRoomTails", tail.jsonPayload)
            if (foreground.value && current.selectedTab == KinTab.STUDIO && prefs.isConfigured())
                loadRoomExtras(id)
        }
        restartRoomPoll()
    }

    private fun watching(id: String) = foreground.value && current.selectedTab == KinTab.STUDIO && studio.selectedTaskId == id

    private fun restartRoomPoll() {
        updateViewing()
        roomPoll?.cancel()
        val id = studio.selectedTaskId ?: return
        if (!watching(id) || !prefs.isConfigured()) return
        roomPoll = viewModelScope.launch {
            while (isActive && watching(id)) {
                if (monitor.state.value.isValidatedInternet) {
                    networkResult {
                        var ask = current.work.roomRequest(id)
                        while (isActive && watching(id)) {
                            val page = withContext(Dispatchers.Default) {
                                val data = payload(relay.getJson(ask.route, ask.query))
                                mutable.update(understood(ask.route, data, ask.told))
                                data.section("room")
                            }
                            ask = current.work.nextRoomPage(id, ask, page) ?: break
                        }
                    }.onFailure {
                        error(Words.sayError(it, Doing.READ))
                    }
                }
                if (task(id)?.pollRoom() == false) break
                delay(2_500)
            }
        }
    }

    fun loadOlderRoom() {
        val id = studio.selectedTaskId ?: return
        val before = current.openRoom()?.firstSeq ?: return
        if (!watching(id) || studio.loadingOlderRoom) return
        work { copy(loadingOlderRoom = true) }
        runAction(Doing.READ) {
            try {
                val room = payload(sync.loadOlderStudioRoom(id, before, limit = 40).getOrThrow())
                if (studio.selectedTaskId == id) mutable.update { it.withOlderRoom(id, room) }
            } finally {
                if (studio.selectedTaskId == id) work { copy(loadingOlderRoom = false) }
            }
        }
    }

    fun editRoomDraft(text: String) = work { copy(roomDraft = text) }
    fun editLaunchDraft(text: String) = work { copy(launchDraft = text) }

    private fun restoreConflict(failures: List<OutboxItemEntity>) {
        val id = studio.selectedTaskId ?: return
        val failed = failures.lastOrNull {
            it.status == "CONFLICT" && it.endpoint == "work/tell" && payload(it.payloadJson).str("id", "taskId") == id
        } ?: return
        if (studio.conflictRequestId == failed.clientRequestId || studio.roomTainted) return
        val draft = payload(failed.payloadJson).str("text", "message") ?: return
        if (studio.roomDraft.isNotBlank() && studio.roomDraft.trim() != draft) return
        work { copy(roomDraft = draft, conflictRequestId = failed.clientRequestId) }
        load(StudioRequests.list)
        restartRoomPoll()
    }

    private fun task(id: String) = current.work.tasks.find { it.ref.raw == id }

    fun tellRoom(text: String = studio.roomDraft) {
        val task = studio.selectedTaskId?.let(::task) ?: return
        if (text.isBlank() || studio.roomTainted) return
        tasks.tell(task, text)
    }
    private fun tell(id: String, text: String, to: Ref?, nod: Boolean): Job? {
        if (text.isBlank() || studio.roomTainted && id == studio.selectedTaskId || studio.tasks.any { it.id == id && it.tainted }) return null
        val task = task(id) ?: return null
        if (id == studio.selectedTaskId) editRoomDraft(text)
        val generation = maxOf(task.generation, studio.generation.takeIf { id == studio.selectedTaskId } ?: 0)
        // Only a word to one helper has to know how that helper stands.
        val rev = to?.takeUnless { it.raw == "all" }?.let { task.seats.find { seat -> seat.helper.ref == it }?.rev ?: 0 }
        val rebase = studio.conflictRequestId.takeIf { id == studio.selectedTaskId }
        val requestId = UUID.randomUUID().toString()
        val ask = StudioRequests.tell(id, text, task.together, to, nod)
        return runAction(Doing.SEND) {
            outbox.enqueueAndSend("WORK_TELL", ask.route, ask.body.toString(), generation, rev, requestId)
            val item = db.outboxDao().get(requestId)
            // A different draft or recipient in the same room does not resolve a 409.
            if (rebase != null && item == null) db.outboxDao().get(rebase)
                ?.takeIf { it.matchesConflict(id, text, to) }?.let { db.outboxDao().delete(it) }
            if (item == null) {
                if (id == studio.selectedTaskId && studio.conflictRequestId == rebase) work {
                    copy(roomDraft = if (roomDraft == text) "" else roomDraft, conflictRequestId = null)
                }
            } else if (item.status == "CONFLICT") {
                restoreConflict(listOf(item))
            }
            if (watching(id)) restartRoomPoll()
        }
    }

    private fun roomAction(ask: Ask, onSuccess: () -> Unit = {}) = runAction {
        val id = ask.told["id"]
        try {
            post(ask)
            onSuccess()
            load(StudioRequests.list)
        } catch (e: RelayException.Conflict) {
            if (studio.selectedTaskId == id) error(Words.sayError(e))
        } finally {
            if (id != null && watching(id)) restartRoomPoll()
        }
    }

    /** Answers what a helper asks for. [forTask] lets the same thing pass for the rest of this task, where [Approval.mayAllowForTask] says so. */
    fun answer(approval: Approval, allow: Boolean, forTask: Boolean = false) = tasks.answer(approval, allow, forTask)
    fun answerApproval(approval: StudioApprovalUi, allow: Boolean, alwaysAllow: Boolean = false) {
        if (studio.selectedTaskId != approval.taskId) return
        val live = studio.pendingApprovals.find { it.id == approval.id && it.taskId == approval.taskId } ?: return
        if (alwaysAllow && !studio.canAlwaysAllow(approval)) {
            error(Words.changed)
            return
        }
        roomAction(StudioRequests.answer(live, studio.generationFor(live.taskId), allow, alwaysAllow))
    }

    fun replyQuestion(id: String, questionId: String, text: String) {
        task(id)?.questions?.find { it.ref.raw == questionId }?.let { tasks.reply(it, text) } ?: error(Words.changed)
    }
    /** Further down the list than has been read so far. */
    fun olderTasks() {
        if (!current.work.hasMore) return
        mutable.update { it.copy(work = it.work.copy(upTo = it.work.upTo + WorkState.PAGE, hasMore = false)) }
        load(StudioRequests.list)
    }
    fun changeSeat(id: String, seatId: String, permission: String, claudeCnDesensitize: Boolean) {
        val task = task(id) ?: return
        val seat = task.seats.find { it.helper.ref.raw == seatId && !it.leads } ?: return error(Words.changed)
        tiers[permission]?.takeIf { it != seat.tier }?.let { tasks.setTier(task, seat, it) }
        if (claudeCnDesensitize != current.work.crew?.veiled) tasks.veil(claudeCnDesensitize)
    }

    fun unseal(id: String, batchId: String) {
        val expected = studio.generationFor(id)
        roomAction(StudioRequests.unseal(id, batchId, expected)) {
            work { withUnsealedBatch(id, batchId, expected) }
            mutable.update { it.copy(work = it.work.withOpened(id, batchId)) }
        }
    }
    fun cancelRun(id: String) { task(id)?.let(tasks::stop) }
    fun archive(id: String, archived: Boolean = true) { task(id)?.let { tasks.putAway(it, archived) } }
    fun rename(id: String, title: String) { task(id)?.let { tasks.rename(it, title) } }
    fun restoreCheckpoint(id: String, checkpointId: String) { task(id)?.let { tasks.goBack(it, Checkpoint(Ref(checkpointId), "", null)) } }
    fun openOutput(id: String, cursor: String? = null) {
        val task = task(id) ?: return
        if (cursor != null) {
            tasks.moreOutput(task)
            return
        }
        val run = task.busy.firstNotNullOfOrNull { it.run } ?: current.work.room?.events?.lastOrNull { it.run != null }?.run
        if (run == null) error(Words.changed) else tasks.readOutput(task, run)
    }
    fun openWorkFile(id: String, path: String) = load(StudioRequests.file(id, path))

    fun launchTask(text: String = studio.launchDraft, options: JsonObject = emptyObject) {
        val crew = options.strings("crew").filter { it != kinHelper.ref.raw }.map(::Ref).ifEmpty { null }
        tasks.launch(NewTask(text, helpers = crew)) { work { copy(launchDraft = if (launchDraft == text) "" else launchDraft) } }
    }

    fun watchTask(enabled: Boolean) {
        val intent = Intent(app, StudioWatchService::class.java)
        if (enabled) ContextCompat.startForegroundService(app, intent.setAction(StudioWatchService.ACTION_START)
            .putExtra(StudioWatchService.EXTRA_TASK_ID, studio.selectedTaskId))
        else app.stopService(intent)
    }

    private fun readSettings(old: SettingsState) = with(prefs) {
        val config = colourConfigJson?.let { runCatching { hostJson.decodeFromString<ColourConfig>(it) }.getOrNull() }
            ?: customHue?.let { ColourConfig(way = ColourWay.OWN, hue = it.toDouble()) } ?: ColourConfig()
        old.copy(baseUrl = baseUrl, phoneToken = phoneToken, tlsPin = tlsPinSha256, sceneId = sceneFromSlug(sceneId),
            fontPack = LivingGlassFonts.resolveFontPack(prefs.fontPack, app),
            surfaceMode = parseSurfaceMode(surfaceMode), colourConfig = config, followLocation = followLocation,
            followWeather = followWeather, manualWeatherSlug = weather35ToSlug(manualWeatherSlug), manualHour = manualHour,
            launcherSeason = LauncherIconCatalog.seasonForAlias(launcherAlias), meterSaveMode = meterSaveMode,
            reducedMotion = reducedMotion, telemetryEnabled = telemetryEnabled, telemetryIntervalMin = telemetryIntervalMin,
            companionFeatureEnabled = companionFeatureEnabled,
            locationMode = locationMode, watchLiveHr = enableWatchLiveHr, lockscreenRedactProactive = lockscreenRedactProactive,
            blacklist = blacklistedPackages.toImmutableSet(), permissions = KeepAlivePermissions.check(app))
    }

    fun importRelayConfigJson(raw: String, address: String = current.settings.baseUrl, fingerprint: String = current.settings.tlsPin) = runAction(Doing.SAVE) {
        val config = if (raw.trim().startsWith("{")) payload(raw) else buildJsonObject { put("code", raw.trim()) }
        val url = (config.str("url", "baseUrl") ?: address).trim().trimEnd('/')
        val pin = config.str("tlsPinSha256", "pin", "tlsPin") ?: fingerprint.takeIf { url == address.trimEnd('/') }.orEmpty()
        val secret = config.str("code", "pairingCode")?.let {
            checkRelayChange(url)
            networkResult { bridge.redeemPair(url, pin, it) }.getOrElse { throw Said("配对失败，请检查地址和配对码") }
        } ?: config.str("token", "phoneToken").orEmpty()
        persistSettings(current.settings.copy(baseUrl = url, phoneToken = secret, tlsPin = pin), verify = true)
        notices.emit("已导入")
    }

    fun previewColour(config: ColourConfig) = settings { copy(colourConfig = config) }
    fun previewHour(hour: Float) = settings { copy(manualHour = hour) }
    fun commitPreview() { saveSettings(current.settings) }
    fun saveRelay(value: SettingsState, test: Boolean) = runAction(Doing.SAVE) {
        persistSettings(value)
        notices.emit(Words.saved)
        if (test) testRelay()
    }

    fun chooseFontPack(pack: FontPack) {
        prefs.fontPack = pack.id
        settings { copy(fontPack = pack) }
    }

    fun syncFontToComputer() = house.setLook(LookChange(fontPack = current.settings.fontPack.id))

    private suspend fun computerFont(allowDefault: Boolean = false): FontPack? {
        val query = if (allowDefault) mapOf("effectiveFont" to "1") else emptyMap()
        val look = payload(relay.getJson(HouseRequests.appearance.route, query))
        val raw = look.obj("livingGlass").str("fontPack") ?: look.str("fontPack")
        if (raw == null) return if (allowDefault) LivingGlassFonts.resolveFontPack(null, app) else null
        if (raw != "native" && raw != "source-han" && FontPack.entries.none { it.id == raw }) return null
        return LivingGlassFonts.resolveFontPack(raw, app)
    }

    fun pullFontFromComputer(onApplied: (previous: FontPack, applied: FontPack, missingLocal: Boolean) -> Unit = { _, _, _ -> }) =
        runAction(Doing.READ) {
            val pack = computerFont(allowDefault = true) ?: throw Said("电脑上还没有可用的字体设置")
            val previous = current.settings.fontPack
            chooseFontPack(pack)
            onApplied(previous, pack, !LivingGlassFonts.isLocallyAvailable(pack, app))
        }

    fun saveSettings(value: SettingsState) = runAction(Doing.SAVE) { persistSettings(value) }

    private suspend fun checkRelayChange(url: String) {
        val old = current.settings.baseUrl
        if (old.isNotBlank() && old.trimEnd('/') != url.trimEnd('/') &&
            (db.outboxDao().observe().first().isNotEmpty() || prefs.operations.isNotEmpty()))
            throw Said("还有没送完的消息或任务，等送完再换地址")
    }

    private suspend fun persistSettings(value: SettingsState, verify: Boolean = false) {
        val old = current.settings
        val relayChanged = value.baseUrl != old.baseUrl || value.phoneToken != old.phoneToken || value.tlsPin != old.tlsPin
        if (relayChanged || verify) {
            checkRelayChange(value.baseUrl)
            if (!value.validRelayConfig()) throw Said("请检查中转地址、访问密钥和证书指纹")
            networkResult { bridge.verifyPairing(value.baseUrl, value.phoneToken.trim(), value.tlsPin) }
                .onFailure {
                    settings { copy(testResult = null) }
                    throw Said("中转验证失败，设置没有保存")
                }
        }
        with(prefs) {
            if (relayChanged) {
                if (old.baseUrl.trimEnd('/') != value.baseUrl.trimEnd('/')) {
                    chatFiles.clear()
                    studioFiles.clear()
                    lastHotScreenEtag = null
                    lastHotScreenRev = 0
                    lastAlertId = null
                    lastBackgroundSyncMs = 0L
                    unreadTargets = emptySet()
                    updateViewing()
                }
                baseUrl = value.baseUrl
                phoneToken = value.phoneToken.trim()
                tlsPinSha256 = value.tlsPin
            }
            sceneId = value.sceneId.slug
            if (value.fontPack != old.fontPack || prefs.hasChosenFontPack) prefs.fontPack = value.fontPack.id
            surfaceMode = value.surfaceMode.name.lowercase()
            colourConfigJson = Json.encodeToString(value.colourConfig)
            followLocation = value.followLocation
            followWeather = value.followWeather
            manualWeatherSlug = value.manualWeatherSlug.slug
            manualHour = value.manualHour
            reducedMotion = value.reducedMotion
            meterSaveMode = value.meterSaveMode
            telemetryEnabled = value.telemetryEnabled
            telemetryIntervalMin = value.telemetryIntervalMin
            locationMode = value.locationMode
            companionFeatureEnabled = value.companionFeatureEnabled
            enableWatchLiveHr = value.watchLiveHr
            lockscreenRedactProactive = value.lockscreenRedactProactive
            blacklistedPackages = value.blacklist
            if (value.launcherSeason != current.settings.launcherSeason) LauncherIconManager.switchSeason(app, this, value.launcherSeason)
            if (relayChanged || value.telemetryEnabled != old.telemetryEnabled || value.telemetryIntervalMin != old.telemetryIntervalMin) {
                if (isConfigured()) TelemetryWorker.schedule(app, telemetryIntervalMin) else TelemetryWorker.cancel(app)
            }
        }
        settings { readSettings(this) }
        if (value.companionFeatureEnabled != old.companionFeatureEnabled) {
            if (!value.companionFeatureEnabled) CompanionForegroundService.stop(app)
            CompanionTileService.setEnabled(app, value.companionFeatureEnabled)
        }
        if (value.launcherSeason != old.launcherSeason) notices.tryEmit("图标已更新，桌面可能稍后刷新")
        if (relayChanged) {
            restartRoomPoll()
            if (prefs.isConfigured()) refresh()
        }
        runAction { WidgetUpdater.updateAll(app) }
    }

    fun testRelay() = runAction {
        val result = bridge.fetchAppStatus()
        result.onSuccess { monitor.updateFromAppStatus(it) }.onFailure { monitor.markVpsUnreachable() }
        settings { copy(testResult = result.fold({ if (it.macOnline) "连接正常" else "中继连接正常，电脑离线" }, { "连接失败，请重试" })) }
    }

    fun saveWeather(config: JsonObject, onSaved: () -> Unit) = runAction(Doing.SAVE) {
        post(Ask("weather/config", body = config))
        onSaved()
        notices.emit(Words.saved)
        fetch(reads("weather/config"))
    }

    fun testWeather(config: JsonObject = emptyObject) = runAction {
        // That it does not work is an answer here, not a refusal.
        val result = networkResult { payload(relay.postJson("weather/test", config.toString())) }
        settings { copy(weather = weather.copy(testResult = result.fold(
            { Words.testSays(it.field("ok") == null || it.flag("ok"), it.num("ms")?.toLong(), it.str("error", "reason", "detail")) }, { Words.sayError(it) }))) }
    }
}

/** A sentence that may be shown as it stands. */
private class Said(message: String) : Exception(message)

internal fun SettingsState.validRelayConfig() =
    baseUrl.toHttpUrlOrNull()?.isHttps == true && baseUrl.startsWith("https://") && phoneToken.trim().length >= AppPrefs.MIN_PHONE_TOKEN_LENGTH &&
        (tlsPin.isBlank() || PinnedTlsFactory.parseSha256Pin(tlsPin) != null)

internal fun OutboxItemEntity.matchesConflict(id: String, text: String, to: Ref?): Boolean {
    if (status != "CONFLICT" || endpoint != "work/tell") return false
    val body = payload(payloadJson)
    return body.str("id", "taskId") == id && body.str("text", "message") == text.trim() && body.str("target") == to?.raw
}

internal fun StudioState.generationFor(id: String) = maxOf(
    generation.takeIf { id == selectedTaskId } ?: 0, tasks.find { it.id == id }?.generation ?: 1)

internal fun StudioState.withUnsealedBatch(id: String, batchId: String, expected: Int): StudioState =
    if (selectedTaskId == id && generationFor(id) == expected)
        copy(unsealedBatches = (unsealedBatches + batchId).toImmutableSet())
    else this

// Create a stable slot only when the request changes. Deltas are collected in that row.
internal fun List<ChatTurnUi>.withLiveReply(id: String?): List<ChatTurnUi> {
    if (id == null || any { it.role == "assistant" && it.requestId == id }) return this
    val question = indexOfLast { it.role == "user" && it.requestId == id }
    if (question < 0) return this
    return toMutableList().apply {
        add(question + 1, ChatTurnUi(id, "assistant", "", "STREAMING", requestId = id))
    }
}

/** A turn as it was written down, with the words [shown] for what it holds. */
internal fun ChatMessageEntity.turn(shown: String): ChatTurnUi {
    val history = decodeTools(tools)
    val steps = history.tools.toToolSteps()
    return ChatTurnUi(localId, role, shown, status, sessionSeq, createdAtMs, clientRequestId, messageId?.let(::Ref), sessionId?.let(::Ref),
        Words.toolHeadline(steps, history.toolSummary), kind, blocksJson, attachmentsJson, steps)
}

private val partialRef = Regex("@kin-ref:[0-9a-fA-F]{0,31}(?![0-9a-fA-F])")
internal fun displayText(wire: String, values: Map<String, String>): String =
    KIN_REF_REGEX.replace(partialRef.replace(wire, "〔私密内容〕")) { values[it.value] ?: "〔私密内容〕" }

internal suspend fun JsonObject.applyImpressionRefresh(
    personId: String, record: (ImpressionRefreshUi) -> Unit, reload: suspend () -> Unit,
) {
    val result = parseImpressionRefresh(personId.takeIf(String::isNotBlank))
    record(result)
    if (result.failedReason != null && result.batchesRun == 0 && rows("refreshed").isEmpty()) return
    networkResult { reload() }.onFailure {
        val reason = Words.sayError(it, Doing.READ)
        val message = listOfNotNull(result.message?.takeIf { result.failedReason != null }, reason).joinToString("\n")
        record(result.copy(failedReason = result.failedReason ?: reason, message = message))
    }
}
