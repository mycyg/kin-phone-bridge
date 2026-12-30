package dev.kinbridge.ui

import androidx.compose.runtime.Immutable
import dev.kinbridge.data.LocationMode
import dev.kinbridge.data.local.OutboxItemEntity
import dev.kinbridge.data.local.VoicePendingEntity
import dev.kinbridge.network.ConnectivitySnapshot
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.theme.*
import kotlinx.collections.immutable.*
import java.time.LocalDate

enum class KinTab { PRESENCE, ALMANAC, STUDIO, SETTINGS }
enum class DialogueDetent { PEEK, HALF, FULL }
enum class AlmanacTab { DAYS, PAGES, MEMORIES, PEOPLE }
enum class StudioGroup { WAITING, RUNNING, DONE, ARCHIVED }

@Immutable data class KinUiState(
    val selectedTab: KinTab = KinTab.PRESENCE,
    val presence: PresenceState = PresenceState(),
    val dialogue: DialogueState = DialogueState(),
    val almanac: AlmanacState = AlmanacState(),
    val studio: StudioState = StudioState(),
    val settings: SettingsState = SettingsState(),
    val connectivity: ConnectivitySnapshot = ConnectivitySnapshot(),
    val error: String? = null,
)

@Immutable data class PresenceState(
    val feeling: String = "", val undertone: String = "", val lingering: String = "",
    val thought: String = "", val activity: String = "",
    val nextThinks: ImmutableList<NextThinkItem> = persistentListOf(),
    val valence: Float = 0f, val arousal: Float = 0f,
    val energy: Int? = null, val boredom: Int? = null, val intimacy: Int? = null,
    val activeDesire: String? = null,
    val dayTimeline: DayTimelineState = DayTimelineState(),
    val owner: OwnerStateUi = OwnerStateUi(), val ambient: AmbientUi = AmbientUi(),
    val nextUp: ImmutableList<NextUpItem> = persistentListOf(),
    val laterDays: ImmutableList<NextUpItem> = persistentListOf(),
)
@Immutable data class OwnerAxisUi(val value: Int?, val band: String?, val signals: ImmutableList<String>)
@Immutable data class OwnerStateUi(
    val status: String = "", val doNotReadToday: Boolean = false,
    val energy: OwnerAxisUi? = null, val company: OwnerAxisUi? = null, val load: OwnerAxisUi? = null,
    val reasoning: String = "", val baselineDays: Int? = null,
)
@Immutable data class HourlyUi(val at: String, val weather: WeatherSlug, val tempC: Double?)
@Immutable data class AmbientUi(
    val city: String = "", val district: String = "", val street: String = "",
    val weather35: String = "", val weatherSlug: WeatherSlug = WeatherSlug.CLEAR,
    val tempC: Double? = null, val feelsLikeC: Double? = null, val aqi: Int? = null,
    val aqiCategory: String = "", val warnings: ImmutableList<String> = persistentListOf(),
    val hourly24: ImmutableList<HourlyUi> = persistentListOf(), val source: String = "",
    val stale: Boolean = false, val lat: Double? = null, val lon: Double? = null,
) {
    val label get() = listOf(city, district, street).filter(String::isNotBlank).distinct().joinToString(" · ")
}
@Immutable data class NextUpItem(val kind: String, val id: String, val title: String, val atMs: Long?)
@Immutable data class DayTimelineState(
    val date: LocalDate = LocalDate.now(), val events: ImmutableList<EntryUi> = persistentListOf(),
    val scrubHour: Float? = null,
)
@Immutable data class ChatTurnUi(
    val id: String, val role: String, val text: String, val status: String,
    val sessionSeq: Long? = null, val createdAtMs: Long? = null, val requestId: String? = null,
)
@Immutable data class ShutterTurnUi(val role: String, val text: String, val wire: String = text)
@Immutable data class SpanUi(val start: Int, val end: Int, val sourceId: String)
@Immutable data class ProvenanceUi(
    val sessionSeq: Long, val litFrom: ImmutableList<EntryUi>, val spans: ImmutableList<SpanUi>,
    val canExclude: Boolean, val canDelete: Boolean,
)
@Immutable data class DialogueState(
    val detent: DialogueDetent = DialogueDetent.PEEK,
    val messages: ImmutableList<ChatTurnUi> = persistentListOf(),
    val loadingOlder: Boolean = false, val hasMoreOlder: Boolean = true,
    val sending: Boolean = false, val streamingText: String = "",
    val shutterActive: Boolean = false, val shutterSending: Boolean = false, val shutterMessages: ImmutableList<ShutterTurnUi> = persistentListOf(),
    val shutterStreaming: String = "", val voiceActive: Boolean = false, val voiceRecording: Boolean = false,
    val voicePendingList: ImmutableList<VoicePendingEntity> = persistentListOf(),
    val voiceTranscript: String? = null, val speech: FilePreviewUi? = null,
    val provenanceSheet: ProvenanceUi? = null, val outboxFailures: ImmutableList<OutboxItemEntity> = persistentListOf(),
)

// A dated piece of writing, calendar event or memory. Keep route-specific metadata for detail views.
@Immutable data class ImpressionSuggestionUi(
    val id: String = "", val action: String = "update", val suggestedText: String = "",
    val suggestedBucket: String = "", val reason: String = "", val createdAt: String? = null,
)
@Immutable data class ImpressionRefreshUi(
    val running: Boolean = false, val hasMore: Boolean = false, val batchesRun: Int = 0,
    val failedReason: String? = null, val message: String? = null,
)
@Immutable data class EntryUi(
    val id: String, val title: String, val text: String, val at: String?, val kind: String,
    val fields: ImmutableMap<String, String> = persistentMapOf(),
    val pendingSuggestions: ImmutableList<ImpressionSuggestionUi> = persistentListOf(),
)
typealias Entries = ImmutableList<EntryUi>
@Immutable data class FilePreviewUi(val path: String, val mime: String, val content: String, val base64: Boolean = false)
@Immutable data class CycleUi(val predictions: Entries, val history: Entries, val summary: EntryUi,
    val nextPredicted: String? = null, val windowStart: String? = null, val windowEnd: String? = null)
@Immutable data class PersonUi(
    val id: String, val name: String, val calledAs: String, val isOwner: Boolean,
    val impressions: ImmutableMap<String, Entries>,
)
@Immutable data class AlmanacState(
    val subTab: AlmanacTab = AlmanacTab.DAYS, val selectedDate: LocalDate = LocalDate.now(),
    val dayTimeline: DayTimelineState = DayTimelineState(), val cycles: ImmutableList<CycleUi> = persistentListOf(),
    val marks: Entries = persistentListOf(), val routines: Entries = persistentListOf(),
    val reminders: Entries = persistentListOf(), val desires: Entries = persistentListOf(),
    val creations: Entries = persistentListOf(), val activeCreation: FilePreviewUi? = null,
    val outings: Entries = persistentListOf(), val memes: Entries = persistentListOf(),
    val diaryEntries: Entries = persistentListOf(), val letters: Entries = persistentListOf(),
    val dreams: Entries = persistentListOf(), val windowNotes: Entries = persistentListOf(),
    val traits: Entries = persistentListOf(), val recallQuery: String = "", val recallResults: Entries = persistentListOf(),
    val eventThreads: Entries = persistentListOf(), val wechatEvents: Entries = persistentListOf(),
    val wechatStatus: EntryUi? = null, val memorySleep: EntryUi? = null,
    val elsewhereItems: Entries = persistentListOf(), val people: ImmutableList<PersonUi> = persistentListOf(),
    val impressionRefresh: ImmutableMap<String, ImpressionRefreshUi> = persistentMapOf(),
    val contactRules: Entries = persistentListOf(), val pagesPreview: Entries = persistentListOf(),
)

@Immutable data class StudioApprovalUi(
    val id: String, val taskId: String, val summary: String, val tainted: Boolean, val highRisk: Boolean,
    val priority: Int = 0, val taskScopeAllowed: Boolean = true,
) {
    val canAlwaysAllow get() = taskScopeAllowed && !tainted && !highRisk
}
@Immutable data class StudioTaskUi(
    val id: String, val title: String, val state: String, val group: StudioGroup, val tainted: Boolean,
    val workerCount: Int, val generation: Int?, val seatRev: Int?, val approvals: ImmutableList<StudioApprovalUi>,
    val questions: Entries, val highRisk: Boolean = false, val results: Entries = persistentListOf(),
    val taskScopeAllowed: Boolean = true,
    val sealedBatches: ImmutableSet<String> = persistentSetOf(),
)
@Immutable data class WeaveKnotUi(val text: String, val evidence: Entries)
@Immutable data class StudioRoomEventUi(
    val id: String, val seq: Long?, val type: String, val actor: String, val text: String,
    val batchId: String?, val blind: Boolean, val knots: ImmutableList<WeaveKnotUi>,
    val files: Entries, val kinNotes: Entries,
)
@Immutable data class StudioSeatUi(
    val id: String, val name: String, val permission: String, val tier: Int?,
    val quotaUsed: Double?, val quotaLimit: Double?, val claudeCnDesensitize: Boolean,
) {
    val quotaFraction get() = quotaLimit?.takeIf { it > 0 }?.let { quotaUsed?.div(it)?.coerceIn(0.0, 1.0) }
}
@Immutable data class StudioState(
    val tasks: ImmutableList<StudioTaskUi> = persistentListOf(), val selectedTaskId: String? = null,
    val generation: Int? = null, val seatRev: Int? = null,
    val roomEvents: ImmutableList<StudioRoomEventUi> = persistentListOf(),
    val unsealedBatches: ImmutableSet<String> = persistentSetOf(),
    val pendingApprovals: ImmutableList<StudioApprovalUi> = persistentListOf(), val pendingQuestions: Entries = persistentListOf(),
    val seats: ImmutableList<StudioSeatUi> = persistentListOf(), val quotas: Entries = persistentListOf(),
    val checkpoints: Entries = persistentListOf(), val recipes: Entries = persistentListOf(),
    val outputCursor: String? = null, val roomTainted: Boolean = false, val outputPages: Entries = persistentListOf(), val filePreview: FilePreviewUi? = null,
    val conflictBanner: String? = null, val roomDraft: String = "", val conflictRequestId: String? = null,
    val watchServiceActive: Boolean = false, val loadingOlderRoom: Boolean = false, val launchDraft: String = "",
) {
    fun canAlwaysAllow(approval: StudioApprovalUi): Boolean =
        selectedTaskId == approval.taskId && !roomTainted && approval.canAlwaysAllow &&
            pendingApprovals.any { it.id == approval.id && it.taskId == selectedTaskId && it.canAlwaysAllow } &&
            tasks.any { it.id == selectedTaskId && !it.tainted && !it.highRisk && it.taskScopeAllowed }
}
@Immutable data class WeatherSettingsUi(
    val provider: String = "", val apiHost: String = "", val authMode: String = "",
    val kid: String = "", val sub: String = "", val iss: String = "", val hasSecret: Boolean = false, val testResult: String? = null,
)
@Immutable data class SettingsState(
    val baseUrl: String = "", val phoneToken: String = "", val tlsPin: String = "", val testResult: String? = null,
    val sceneId: SceneId = SceneId.SUMMER_1, val surfaceMode: SurfaceMode = SurfaceMode.CLEAR,
    val colourConfig: ColourConfig = ColourConfig(), val followLocation: Boolean = true,
    val followWeather: Boolean = true, val manualWeatherSlug: WeatherSlug = WeatherSlug.CLEAR,
    val manualHour: Float? = null, val launcherSeason: Season = Season.SUMMER,
    val meterSaveMode: Boolean = false, val reducedMotion: Boolean = false,
    val weather: WeatherSettingsUi = WeatherSettingsUi(), val telemetryEnabled: Boolean = true,
    val telemetryIntervalMin: Long = 15L, val locationMode: LocationMode = LocationMode.OFF,
    val companionFeatureEnabled: Boolean = false,
    val watchLiveHr: Boolean = true, val lockscreenRedactProactive: Boolean = true,
    val blacklist: ImmutableSet<String> = persistentSetOf(), val permissions: PermissionStatusSummary? = null,
    val health: EntryUi? = null, val frozen: Boolean = false,
)
