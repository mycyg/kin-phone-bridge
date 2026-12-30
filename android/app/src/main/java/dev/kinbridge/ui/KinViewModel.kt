package dev.kinbridge.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.data.LocationMode
import dev.kinbridge.data.local.*
import dev.kinbridge.network.*
import dev.kinbridge.service.*
import dev.kinbridge.telemetry.TelemetryWorker
import dev.kinbridge.ui.scene.*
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
import java.time.LocalDate
import java.util.UUID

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
        RelayPlateFetcher(app, prefs, db.scenePlateCacheDao(), monitor, relay), viewModelScope)
    val companionState = CompanionStateHolder.state
    private val mutable = MutableStateFlow(KinUiState(settings = readSettings(SettingsState())))
    val state = mutable.asStateFlow()
    private val current get() = mutable.value
    private val studio get() = current.studio
    private val foreground = MutableStateFlow(false)
    private val notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val feedback = notices.asSharedFlow()
    private var calendarCache: JsonObject? = null
    private var ticker: Job? = null
    private var roomPoll: Job? = null
    private var shutter: Job? = null
    private var chat: Job? = null
    private var chatId: String? = null

    private fun dialogue(change: DialogueState.() -> DialogueState) = mutable.update { it.copy(dialogue = it.dialogue.change()) }
    private fun work(change: StudioState.() -> StudioState) = mutable.update { it.copy(studio = it.studio.change()) }
    private fun settings(change: SettingsState.() -> SettingsState) = mutable.update { it.copy(settings = it.settings.change()) }
    private fun pages(change: AlmanacState.() -> AlmanacState) = mutable.update { it.copy(almanac = it.almanac.change()) }
    private fun error(message: String?) = mutable.update { it.copy(error = message) }
    fun clearError() = error(null)
    fun microphoneDenied() { notices.tryEmit("请允许录音后再试") }

    private fun runAction(block: suspend () -> Unit) = viewModelScope.launch {
        networkResult { block() }.onFailure {
            error(when (it) {
                is RelayException -> it.message
                is IOException -> "连接中断，请稍后重试"
                else -> "操作未完成，请检查设置"
            })
        }
    }

    init {
        viewModelScope.launch {
            monitor.state.collect { net -> mutable.update { it.copy(connectivity = net) } }
        }
        for (key in listOf("presence", "ambient", "calendar7d", "pagesPreview", "studioActive", "studioRoomTails")) {
            viewModelScope.launch {
                db.snapshotDao().observe(key).filterNotNull().distinctUntilChanged().collect { apply(key, payload(it.jsonPayload)) }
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
                combine(db.chatMessageDao().observe(), container.transport.streaming) { rows, stream -> rows to stream }
                    .collectLatest { (rows, stream) -> renderDialogue(rows, stream) }
            }
        }
    }

    fun onForeground() {
        if (foreground.value) return
        foreground.value = true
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
        restartRoomPoll()
        refreshTab()
    }

    fun onBackground() {
        foreground.value = false
        roomPoll?.cancel()
        ticker?.cancel()
        closeShutter()
        refs.clear()
        dialogue { copy(messages = persistentListOf(), streamingText = "", provenanceSheet = null) }
    }

    override fun onCleared() {
        onBackground()
        scenePlateManager.clear()
        super.onCleared()
    }

    fun handleIntent(intent: Intent?) {
        val target = intent?.getStringExtra(EXTRA_OPEN_TAB)?.lowercase() ?: return
        closeShutter()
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
    }

    fun selectTab(tab: KinTab) {
        if (current.selectedTab == tab) return
        if (current.selectedTab == KinTab.STUDIO && studio.selectedTaskId != null) selectTask(null)
        scrubOrbit(null)
        mutable.update { it.copy(selectedTab = tab) }
        restartRoomPoll()
        refreshTab()
    }

    private fun apply(route: String, json: JsonObject, query: Map<String, String> = emptyMap()) {
        if (route == "calendar7d") calendarCache = json
        val now = System.currentTimeMillis()
        mutable.update { it.withSection(route, json, now, query) }
    }

    private suspend fun fetch(route: String, query: Map<String, String> = emptyMap()) {
        val response = if (route in setOf("creations/file", "work/file")) relay.getPreview(route, query)
            else relay.getJson(route, query)
        val data = payload(response)
        if (route == "chat/provenance" && (!foreground.value || current.dialogue.shutterActive)) return
        if ((route.startsWith("work/") || route in roomExtras) &&
            (query["id"] ?: query["workId"]) != studio.selectedTaskId) return
        apply(route, data, query)
    }

    private fun load(route: String, query: Map<String, String> = emptyMap()) = runAction { fetch(route, query) }

    private fun refreshTab() {
        if (!foreground.value || !prefs.isConfigured()) return
        when (current.selectedTab) {
            KinTab.PRESENCE -> {
                listOf("home", "rhythm", "ambient", "owner-state", "work").forEach { load(it) }
                selectDate(LocalDate.now())
            }
            KinTab.ALMANAC -> when (current.almanac.subTab) {
                AlmanacTab.DAYS -> {
                    selectDate(current.almanac.selectedDate)
                }
                AlmanacTab.PAGES -> {
                    listOf("creations", "memes", "diary", "letters", "dreams", "window-notes", "traits").forEach { load(it) }
                    runAction {
                        try { fetch("explore") } catch (e: RelayException.HttpError) {
                            if (e.code != 404) throw e
                            fetch("outing")
                        }
                    }
                }
                AlmanacTab.MEMORIES -> listOf("memories/events", "wechat-archive/events",
                    "wechat-archive/status", "memory/sleep", "elsewhere").forEach { load(it) }
                AlmanacTab.PEOPLE -> {
                    runAction {
                        fetch("people")
                        current.almanac.people.forEach { load("impressions", mapOf("id" to it.id)) }
                    }
                    load("contact")
                }
            }
            KinTab.STUDIO -> {
                listOf("work", "orchestrator/quota").forEach { load(it) }
                studio.selectedTaskId?.let(::loadRoomExtras)
            }
            KinTab.SETTINGS -> {
                load("weather/config")
                load("health")
            }
        }
    }

    fun refresh() = runAction {
        val status = bridge.fetchAppStatus().getOrThrow()
        monitor.updateFromAppStatus(status)
        val since = db.chatMessageDao().latestConfirmedSeq()
        sync.syncHotScreen(force = true).getOrThrow()
        if (status.macOnline) {
            refreshTab()
            sync.reconcileChatSince(since).getOrThrow()
            outbox.flushPending()
        }
    }

    fun selectAlmanacTab(tab: AlmanacTab) {
        pages { copy(subTab = tab) }
        if (current.selectedTab == KinTab.ALMANAC) refreshTab()
    }

    fun selectDate(date: LocalDate) {
        if (current.almanac.selectedDate != date) {
            pages { copy(selectedDate = date, dayTimeline = DayTimelineState(date), marks = persistentListOf(),
                reminders = persistentListOf(), routines = persistentListOf(), cycles = persistentListOf()) }
            calendarCache?.let { apply("calendar7d", it) }
        }
        if (!prefs.isConfigured()) return
        val query = mapOf("date" to date.toString())
        load("day-timeline", query)
        load("calendar", query)
    }

    fun scrubOrbit(hour: Float?) = mutable.update {
        it.copy(presence = it.presence.copy(dayTimeline = it.presence.dayTimeline.copy(scrubHour = hour)))
    }

    fun closeCreation() = pages { copy(activeCreation = null) }
    fun closeWorkFile() = work { copy(filePreview = null) }
    fun clearSpeech() = dialogue { copy(speech = null) }
    fun releaseManualWeatherPin() {
        scrubOrbit(null)
        saveSettings(current.settings.copy(followWeather = true, manualHour = null))
    }
    fun refreshPermissions() = settings { copy(permissions = HyperOsPermissions.check(app)) }

    private fun ownerAction(action: String, fields: JsonObjectBuilder.() -> Unit) = runAction {
        post("owner-state", buildJsonObject { put("action", action); fields() })
        fetch("owner-state")
        notices.emit("已保存")
    }
    fun optOutOwnerStateToday(enabled: Boolean) = ownerAction("opt-out-today") { put("enabled", enabled) }
    fun correctOwnerState(axis: String, band: String, note: String = "") = ownerAction("correct") {
        put("axis", axis); put("band", band); put("note", note)
    }
    fun clearOwnerCorrection(axis: String? = null) = ownerAction("clear-correction") { put("axis", axis) }

    private suspend fun refreshCalendar() = fetch("calendar", mapOf("date" to current.almanac.selectedDate.toString()))
    fun skipNextRoutine(id: String, skip: Boolean) = runAction {
        post("calendar", buildJsonObject { put("action", if (skip) "skip-next" else "unskip-next"); put("id", id) })
        refreshCalendar()
    }
    fun archiveDesires(ids: List<String>) = runAction {
        post("desires/archive", buildJsonObject { put("desire_ids", JsonArray(ids.map(::JsonPrimitive))) })
        mutable.update { state ->
            val removed = state.almanac.desires.filter { it.id in ids }
            state.copy(presence = state.presence.copy(
                laterDays = state.presence.laterDays.filterNot { it.kind == "desire" && it.id in ids }.toImmutableList(),
                activeDesire = state.presence.activeDesire?.takeUnless { title ->
                removed.any { it.text == title || it.title == title }
            }), almanac = state.almanac.copy(desires = state.almanac.desires.filterNot { it.id in ids }.toImmutableList()))
                .withUpcoming(System.currentTimeMillis())
        }
        refreshCalendar()
    }
    fun saveRecipe(taskId: String) = runAction {
        if (studio.roomTainted || studio.tasks.none { it.id == taskId && !it.tainted }) return@runAction
        post("skills/recipes", buildJsonObject { put("taskId", taskId) })
        notices.emit("已保存")
        fetch("skills/recipes", workIdQuery(taskId))
    }
    fun setHealthFreeze(untilIso: String?) = runAction {
        post("health/freeze", buildJsonObject { put("frozen", untilIso != null); put("until", untilIso) })
        fetch("health")
    }
    fun deleteVoicePending(id: String) = runAction {
        val dao = db.voicePendingDao()
        val row = dao.get(id) ?: return@runAction
        withContext(Dispatchers.IO) {
            val file = File(row.filePath)
            if (file.exists() && !file.delete()) throw IllegalStateException("录音删除失败")
        }
        dao.delete(row)
    }

    fun openCreation(path: String) = load("creations/file", mapOf("path" to path))
    fun recall(query: String) {
        pages { copy(recallQuery = query, recallResults = persistentListOf()) }
        if (query.isNotBlank()) load("recall", mapOf("q" to query))
    }

    private suspend fun post(route: String, body: JsonObject): JsonObject {
        val result = payload(relay.postJson(route, body.toString()))
        if (result.str("ok", "success") == "false" || result["error"] is JsonPrimitive && result.str("error") != null)
            throw IOException("操作未完成")
        return result
    }

    fun refreshImpressions(personId: String) {
        val status = current.almanac.impressionRefresh[personId] ?: ImpressionRefreshUi()
        if (status.running) return
        fun record(next: ImpressionRefreshUi) = pages {
            copy(impressionRefresh = (impressionRefresh + (personId to next)).toImmutableMap())
        }
        record(status.copy(running = true, failedReason = null, message = null))
        viewModelScope.launch {
            val response = networkResult {
                val raw = relay.postJson("impressions/refresh", buildJsonObject { put("personId", personId) }.toString())
                payload(raw).ifEmpty { throw IOException("未收到整理结果") }
            }.getOrElse {
                val msg = it.message ?: "连接中断"
                record(status.copy(running = false, failedReason = msg, message = "整理失败：$msg"))
                return@launch
            }
            response.applyImpressionRefresh(personId, ::record) { fetch("impressions", mapOf("id" to personId)) }
        }
    }

    fun resolveImpressionSuggestion(personId: String, itemId: String, suggestionId: String, accept: Boolean) = runAction {
        val result = post("impressions/edit", impressionEditSuggestionBody(personId, itemId, accept, suggestionId))
        val query = mapOf("id" to personId)
        if (result.obj("person").field("items", "buckets", "impressions") != null) apply("impressions", result, query)
        else fetch("impressions", query)
        notices.tryEmit(if (accept) "已采用更新" else "已保留原样")
    }

    fun correct(id: String, text: String) = runAction {
        post("correct", buildJsonObject { put("id", id); put("text", text) })
        recall(current.almanac.recallQuery)
    }

    fun replyDiary(id: String, text: String) = runAction {
        val request = outbox.enqueueAndSend("DIARY_REPLY", "diary/reply",
            diaryReplyBody(id, text).toString())
        if (db.outboxDao().get(request) == null) fetch("diary")
    }

    fun openLetter(id: String) = runAction {
        val result = post("letters/read", buildJsonObject { put("id", id) })
        pages { copy(letters = letters.withReadLetter(id, result)) }
        fetch("letters")
    }

    fun setDetent(detent: DialogueDetent) = dialogue { copy(detent = detent) }

    private suspend fun renderDialogue(rows: List<ChatMessageEntity>, stream: Pair<String, String>?) {
        val wire = stream?.second.orEmpty()
        val keys = (rows.asSequence().map { it.text } + wire)
            .flatMap { KIN_REF_REGEX.findAll(it).map { match -> match.value } }.distinct().toList()
        fun display(values: Map<String, String>) {
            if (!foreground.value) return
            val messages = rows.filterNot {
                it.status == "STREAMING_PARTIAL" && stream != null && it.clientRequestId == stream.first
            }.map {
                ChatTurnUi(it.localId, it.role, displayText(it.text, values), it.status, it.sessionSeq, it.createdAtMs, it.clientRequestId)
            }.toMutableList()
            val bubble = displayText(wire, values)
            if (stream != null && bubble.isNotBlank() && messages.none { it.role == "assistant" && it.requestId == stream.first })
                messages += ChatTurnUi(stream.first, "assistant", bubble, "STREAMING")
            dialogue { copy(messages = messages.toImmutableList(), streamingText = bubble) }
        }
        display(emptyMap())
        if (keys.isNotEmpty()) networkResult { refs.resolveAll(keys) }.onSuccess { display(it) }
    }

    fun sendMessage(text: String) {
        if (text.isBlank()) return
        if (current.dialogue.shutterActive) {
            sendWhisper(text)
            return
        }
        if (chat?.isActive == true) return
        val id = UUID.randomUUID().toString()
        chatId = id
        dialogue { copy(sending = true) }
        chat = runAction {
            try {
                val before = db.chatMessageDao().latestConfirmedSeq()
                val now = System.currentTimeMillis()
                db.chatMessageDao().upsert(ChatMessageEntity("user:$id", null, id, "user", text, "PENDING", now, now))
                outbox.enqueueAndSend("CHAT_SEND", "app/chat/send", buildJsonObject { put("text", text) }.toString(),
                    existingRequestId = id)
                if (db.outboxDao().get(id) == null) sync.reconcileChatSince(before)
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
        val id = container.transport.streaming.value?.first ?: chatId ?: return
        runAction { post("app/chat/abort", buildJsonObject { put("clientRequestId", id) }) }
    }

    fun retryOutbox(requestId: String) = runAction {
        val failed = db.outboxDao().get(requestId) ?: return@runAction
        val before = if (failed.kind == "CHAT_SEND") db.chatMessageDao().latestConfirmedSeq() else null
        if (failed.status == "CONFLICT" && failed.endpoint == "work/tell") {
            selectTask(payload(failed.payloadJson).str("id", "taskId"))
            selectTab(KinTab.STUDIO)
            restoreConflict(listOf(failed))
            return@runAction
        }
        outbox.retryItem(requestId)
        if (db.outboxDao().get(requestId) == null) {
            if (failed.kind == "WORK_TELL") {
                val body = payload(failed.payloadJson)
                if (studio.selectedTaskId == body.str("id") && studio.roomDraft == body.str("text")) editRoomDraft("")
            }
            if (failed.kind == "CHAT_SEND") sync.reconcileChatSince(before).getOrThrow()
            refreshTab()
        }
    }

    fun loadOlderChat() {
        val d = current.dialogue
        if (d.loadingOlder || !d.hasMoreOlder || d.shutterActive) return
        val before = d.messages.mapNotNull { it.sessionSeq }.minOrNull() ?: return
        dialogue { copy(loadingOlder = true) }
        runAction {
            try {
                val count = sync.loadOlderChatHistory(before).getOrThrow()
                dialogue { copy(hasMoreOlder = count > 0) }
            } finally { dialogue { copy(loadingOlder = false) } }
        }
    }

    fun openShutter() {
        if (!foreground.value) return
        if (current.dialogue.voiceRecording) recordVoice(false)
        dialogue { copy(shutterActive = true, detent = DialogueDetent.FULL, voiceActive = false, provenanceSheet = null) }
    }

    fun sendWhisper(text: String) {
        if (!current.dialogue.shutterActive || text.isBlank()) return
        if (!foreground.value || shutter?.isActive == true) return
        val body = whisperBody(text, current.dialogue.shutterMessages)
        dialogue { copy(shutterSending = true, shutterMessages = (shutterMessages + ShutterTurnUi("user", text)).toImmutableList()) }
        shutter = runAction {
            val reply = ReplyStream()
            try {
                relay.streamNdjson("chat/ephemeral", body.toString(), ephemeral = true).collect { line ->
                    val wire = reply.accept(line)
                    dialogue { copy(shutterStreaming = displayText(wire, emptyMap())) }
                }
                val wire = reply.finish()
                val keys = KIN_REF_REGEX.findAll(wire).map { it.value }.toList()
                val values = networkResult { refs.resolveAll(keys) }.getOrDefault(emptyMap())
                currentCoroutineContext().ensureActive()
                if (wire.isNotBlank()) dialogue {
                    copy(shutterMessages = (shutterMessages + ShutterTurnUi("assistant", displayText(wire, values), wire)).toImmutableList())
                }
            } finally { if (shutter == currentCoroutineContext()[Job]) dialogue { copy(shutterStreaming = "", shutterSending = false) } }
        }
    }

    fun closeShutter() {
        shutter?.cancel()
        shutter = null
        if (current.dialogue.shutterActive) refs.clear()
        dialogue { copy(shutterActive = false, shutterSending = false, shutterMessages = persistentListOf(), shutterStreaming = "") }
    }

    fun showProvenance(seq: Long) = load("chat/provenance", mapOf("sessionSeq" to seq.toString()))
    fun closeProvenance() = dialogue { copy(provenanceSheet = null) }
    fun excludeSource(seq: Long, sourceId: String) = runAction {
        post("chat/provenance/exclude", buildJsonObject { put("sessionSeq", seq); put("sourceId", sourceId) })
        showProvenance(seq)
    }

    fun deleteMessageMemory(seq: Long) = runAction {
        relay.deleteJson("chat/message-memory", mapOf("sessionSeq" to seq.toString()))
        refs.clear()
        closeProvenance()
    }

    fun setVoiceActive(active: Boolean) {
        if (active) closeShutter()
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
        val transcript = response.str("text", "transcript", "result") ?: throw IOException("没有识别出语音")
        dialogue { copy(voiceTranscript = transcript) }
        dao.delete(recording)
        withContext(Dispatchers.IO) { file.delete() }
    }

    fun speak(text: String) = runAction {
        if (current.dialogue.shutterActive) return@runAction
        val body = buildJsonObject { put("text", text) }
        val audio = payload(relay.getPreview("speak", emptyMap(), body.toString())).parsePreview("speech")
        dialogue { copy(speech = audio) }
    }

    private fun loadRoomExtras(id: String) {
        roomExtras.forEach { load(it, workIdQuery(id)) }
    }

    fun selectTask(id: String?) {
        if (studio.selectedTaskId == id) return
        val task = studio.tasks.find { it.id == id }
        val approvals = studio.pendingApprovals.filter { it.taskId == id }.ifEmpty { task?.approvals.orEmpty() }
        work {
            StudioState(tasks = tasks, selectedTaskId = id, generation = task?.generation, seatRev = task?.seatRev,
                pendingApprovals = if (id == null) tasks.flatMap { it.approvals }.toImmutableList() else approvals.toImmutableList(),
                pendingQuestions = task?.questions ?: persistentListOf(), quotas = quotas,
                launchDraft = launchDraft, watchServiceActive = watchServiceActive)
        }
        restoreConflict(current.dialogue.outboxFailures)
        if (id != null) runAction {
            val tail = db.snapshotDao().get("studioRoomTails")
            if (id != studio.selectedTaskId) return@runAction
            if (tail != null) apply("studioRoomTails", payload(tail.jsonPayload))
            if (foreground.value && current.selectedTab == KinTab.STUDIO && prefs.isConfigured())
                loadRoomExtras(id)
        }
        restartRoomPoll()
    }

    private fun watching(id: String) = foreground.value && current.selectedTab == KinTab.STUDIO && studio.selectedTaskId == id

    private fun restartRoomPoll() {
        roomPoll?.cancel()
        val id = studio.selectedTaskId ?: return
        if (!watching(id) || !prefs.isConfigured()) return
        roomPoll = viewModelScope.launch {
            while (isActive && watching(id)) {
                if (monitor.state.value.isValidatedInternet) {
                    networkResult { fetch("work/room", mapOf("id" to id)) }.onFailure {
                        if (it is RelayException) error(it.message) else error("工作室暂时无法刷新")
                    }
                }
                delay(2_500)
            }
        }
    }

    fun loadOlderRoom() {
        val id = studio.selectedTaskId ?: return
        val before = studio.roomEvents.mapNotNull { it.seq }.minOrNull() ?: return
        if (!watching(id) || studio.loadingOlderRoom) return
        work { copy(loadingOlderRoom = true) }
        runAction {
            try {
                val room = payload(sync.loadOlderStudioRoom(id, before).getOrThrow())
                if (studio.selectedTaskId == id) work { room.parseRoom(this, older = true) }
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
        if (studio.conflictRequestId == failed.clientRequestId) return
        work { copy(roomDraft = roomDraft.ifBlank { payload(failed.payloadJson).str("text").orEmpty() },
            conflictRequestId = failed.clientRequestId, conflictBanner = failed.lastError) }
        restartRoomPoll()
    }

    fun tellRoom(text: String = studio.roomDraft) {
        val id = studio.selectedTaskId ?: return
        if (text.isBlank() || studio.roomTainted || studio.tasks.any { it.id == id && it.tainted }) return
        editRoomDraft(text)
        val generation = studio.generation
        val rev = studio.seatRev
        if (generation == null || rev == null) {
            restartRoomPoll()
            error("正在同步房间，请稍后再发")
            return
        }
        val rebase = studio.conflictRequestId
        val requestId = UUID.randomUUID().toString()
        runAction {
            val body = buildJsonObject { put("id", id); put("text", text) }
            outbox.enqueueAndSend("WORK_TELL", "work/tell", body.toString(), generation, rev, requestId)
            val item = db.outboxDao().get(requestId)
            // Once the replacement is durable, only that request can be retried.
            if (rebase != null) db.outboxDao().get(rebase)?.let { db.outboxDao().delete(it) }
            if (item == null) {
                if (id == studio.selectedTaskId) work {
                    copy(roomDraft = if (roomDraft == text) "" else roomDraft, conflictBanner = null, conflictRequestId = null)
                }
            } else if (item.status == "CONFLICT") {
                restoreConflict(listOf(item))
            } else if (id == studio.selectedTaskId && rebase != null) {
                work { copy(conflictBanner = null, conflictRequestId = null) }
            }
            if (watching(id)) restartRoomPoll()
        }
    }

    private fun roomAction(path: String, body: JsonObject, onSuccess: () -> Unit = {}) = runAction {
        val id = body.str("id", "workId")
        try {
            post(path, body)
            onSuccess()
            load("work")
        } catch (e: RelayException.Conflict) {
            if (studio.selectedTaskId == id) work { copy(conflictBanner = "房间已有更新，请核对后再试") }
        } finally {
            if (id != null && watching(id)) restartRoomPoll()
        }
    }

    fun answerApproval(approval: StudioApprovalUi, allow: Boolean, alwaysAllow: Boolean = false) {
        if (studio.selectedTaskId != approval.taskId) return
        val live = studio.pendingApprovals.find { it.id == approval.id && it.taskId == approval.taskId } ?: return
        if (alwaysAllow && !studio.canAlwaysAllow(approval)) {
            error("授权条件已变化，请重新确认")
            return
        }
        roomAction("work/answer", live.answerBody(allow, alwaysAllow))
    }

    fun replyQuestion(id: String, questionId: String, text: String) =
        roomAction("work/reply", buildJsonObject {
            put("id", id); put("questionId", questionId); put("text", text); put("requestId", UUID.randomUUID().toString())
            if (id == studio.selectedTaskId) {
                studio.generation?.let { put("expectedGeneration", it) }
                studio.seatRev?.let { put("expectedSeatRev", it) }
            }
        })

    fun changeSeat(id: String, seatId: String, permission: String, claudeCnDesensitize: Boolean) =
        roomAction("work/seat", buildJsonObject {
            put("id", id); put("seatId", seatId); put("permission", permission); put("claudeCnDesensitize", claudeCnDesensitize)
            put("requestId", UUID.randomUUID().toString())
            if (id == studio.selectedTaskId) studio.seatRev?.let { put("expectedSeatRev", it) }
        })

    fun unseal(id: String, batchId: String) {
        val expected = studio.generationFor(id)
        roomAction("work/unseal", buildJsonObject {
            put("id", id); put("batchId", batchId); put("expectedGeneration", expected)
        }) {
            work { withUnsealedBatch(id, batchId, expected) }
        }
    }
    fun cancelRun(id: String) = roomAction("work/cancel-run", buildJsonObject { put("id", id) })
    fun archive(id: String, archived: Boolean = true) =
        roomAction("work/archive", buildJsonObject { put("id", id); put("archived", archived) })
    fun rename(id: String, title: String) =
        roomAction("work/rename", buildJsonObject { put("id", id); put("title", title) })
    fun restoreCheckpoint(id: String, checkpointId: String) =
        roomAction("steward/checkpoints/restore", restoreCheckpointBody(id, checkpointId))
    fun openOutput(id: String, cursor: String? = null) = load("work/output", buildMap {
        put("id", id)
        if (cursor != null) put("cursor", cursor)
    })
    fun openWorkFile(id: String, path: String) = load("work/file", workFileQuery(id, path))

    fun launchTask(text: String = studio.launchDraft, options: JsonObject = emptyObject) = runAction {
        val result = post("work/launch", options + buildJsonObject { put("text", text) })
        work { copy(launchDraft = if (launchDraft == text) "" else launchDraft) }
        result.section("task").str("id", "taskId")?.let(::selectTask)
        fetch("work")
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
            surfaceMode = parseSurfaceMode(surfaceMode), colourConfig = config, followLocation = followLocation,
            followWeather = followWeather, manualWeatherSlug = weather35ToSlug(manualWeatherSlug), manualHour = manualHour,
            launcherSeason = LauncherIconCatalog.seasonForAlias(launcherAlias), meterSaveMode = meterSaveMode,
            reducedMotion = reducedMotion, telemetryEnabled = telemetryEnabled, telemetryIntervalMin = telemetryIntervalMin,
            companionFeatureEnabled = companionFeatureEnabled,
            locationMode = locationMode, watchLiveHr = enableWatchLiveHr, lockscreenRedactProactive = lockscreenRedactProactive,
            blacklist = blacklistedPackages.toImmutableSet(), permissions = HyperOsPermissions.check(app))
    }

    fun importRelayConfigJson(raw: String): Result<String> = runCatching {
        val config = payload(raw)
        val url = config.str("url", "baseUrl").orEmpty()
        val secret = config.str("token", "phoneToken").orEmpty()
        persistSettings(current.settings.copy(baseUrl = url, phoneToken = secret, tlsPin = config.str("pin", "tlsPin").orEmpty()))
        "已导入并保存"
    }

    fun previewColour(config: ColourConfig) = settings { copy(colourConfig = config) }
    fun previewHour(hour: Float) = settings { copy(manualHour = hour) }
    fun commitPreview() { saveSettings(current.settings) }
    fun saveRelay(value: SettingsState, test: Boolean) = runAction {
        persistSettings(value)
        notices.emit("已保存")
        if (test) testRelay()
    }

    fun saveSettings(value: SettingsState) = runAction { persistSettings(value) }

    private fun persistSettings(value: SettingsState) {
        val old = current.settings
        val relayChanged = value.baseUrl != old.baseUrl || value.phoneToken != old.phoneToken || value.tlsPin != old.tlsPin
        with(prefs) {
            if (relayChanged) {
                require(value.validRelayConfig())
                baseUrl = value.baseUrl
                phoneToken = value.phoneToken
                tlsPinSha256 = value.tlsPin
            }
            sceneId = value.sceneId.slug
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
            if (old.locationMode != LocationMode.OFF && locationMode == LocationMode.OFF && telemetryEnabled && isConfigured()) {
                TelemetryWorker.syncNow(app)
            }
            if (relayChanged || value.telemetryEnabled != old.telemetryEnabled || value.telemetryIntervalMin != old.telemetryIntervalMin) {
                if (telemetryEnabled && isConfigured()) TelemetryWorker.schedule(app, telemetryIntervalMin) else TelemetryWorker.cancel(app)
            }
        }
        settings { readSettings(this) }
        if (!value.companionFeatureEnabled && CompanionStateHolder.state.value.running) {
            CompanionForegroundService.stop(app)
        } else if (value.companionFeatureEnabled != old.companionFeatureEnabled) {
            CompanionTileService.requestUpdate(app)
        }
        if (value.launcherSeason != old.launcherSeason) notices.tryEmit("图标将在桌面刷新后切换")
        if (relayChanged) {
            restartRoomPoll()
            if (prefs.isConfigured()) refresh()
        }
        runAction { WidgetUpdater.updateAll(app) }
    }

    fun testRelay() = runAction {
        val result = bridge.fetchAppStatus()
        result.onSuccess { monitor.updateFromAppStatus(it) }.onFailure { monitor.markVpsUnreachable() }
        settings { copy(testResult = result.fold({ if (it.macOnline) "已连接 Kin" else "中继已连接，桌面端离线" }, { "连接失败" })) }
    }

    fun saveWeather(config: JsonObject, onSaved: () -> Unit) = runAction {
        post("weather/config", config)
        onSaved()
        notices.emit("已保存")
        fetch("weather/config")
    }

    fun testWeather(config: JsonObject = emptyObject) = runAction {
        val result = networkResult { post("weather/test", config) }
        settings { copy(weather = weather.copy(testResult = result.fold(
            { it.str("message", "result") ?: "天气服务已连接" }, { "天气服务连接失败" }))) }
    }
}

internal fun SettingsState.validRelayConfig() =
    baseUrl.toHttpUrlOrNull()?.isHttps == true && baseUrl.startsWith("https://") && phoneToken.trim().length >= AppPrefs.MIN_PHONE_TOKEN_LENGTH &&
        (tlsPin.isBlank() || PinnedTlsFactory.parseSha256Pin(tlsPin) != null)

internal fun StudioState.generationFor(id: String) = generation ?: tasks.find { it.id == id }?.generation ?: 1

internal fun StudioState.withUnsealedBatch(id: String, batchId: String, expected: Int): StudioState =
    if (selectedTaskId == id && generationFor(id) == expected)
        copy(unsealedBatches = (unsealedBatches + batchId).toImmutableSet())
    else this

internal val roomExtras = listOf("steward/checkpoints", "skills/recipes")
internal fun workIdQuery(id: String) = mapOf("workId" to id)
internal fun restoreCheckpointBody(id: String, checkpointId: String) = buildJsonObject {
    put("workId", id)
    put("tree", checkpointId)
}

internal fun workFileQuery(id: String, path: String) = mapOf("id" to id, "file" to path)

internal fun diaryReplyBody(id: String, text: String) = buildJsonObject {
    put("reflection_id", id)
    put("text", text)
}

internal fun whisperBody(text: String, history: List<ShutterTurnUi>) = buildJsonObject {
    put("text", text)
    putJsonArray("history") {
        history.takeLast(20).forEach { turn ->
            addJsonObject {
                put("role", turn.role)
                put("text", turn.wire)
            }
        }
    }
}

internal fun StudioApprovalUi.answerBody(allow: Boolean, alwaysAllow: Boolean) = buildJsonObject {
    put("id", taskId)
    put("approvalId", id)
    put("allow", allow)
    put("scope", if (allow && alwaysAllow && canAlwaysAllow) "task" else "once")
}

private val partialRef = Regex("@kin-ref:[0-9a-fA-F]{0,31}(?![0-9a-fA-F])")
internal fun displayText(wire: String, values: Map<String, String>): String =
    KIN_REF_REGEX.replace(partialRef.replace(wire, "〔私密内容〕")) { values[it.value] ?: "〔私密内容〕" }

internal suspend fun JsonObject.applyImpressionRefresh(
    personId: String, record: (ImpressionRefreshUi) -> Unit, reload: suspend () -> Unit,
) {
    val result = parseImpressionRefresh(personId)
    record(result)
    if (result.failedReason != null && result.batchesRun == 0 && rows("refreshed").isEmpty()) return
    networkResult { reload() }.onFailure {
        val reason = it.message ?: "连接中断"
        val message = listOfNotNull(result.message?.takeIf { result.failedReason != null }, "印象加载失败：$reason")
            .joinToString("\n")
        record(result.copy(failedReason = result.failedReason ?: reason, message = message))
    }
}
