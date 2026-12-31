package dev.kinbridge.ui

import androidx.compose.runtime.Immutable
import dev.kinbridge.data.LocationMode
import dev.kinbridge.data.local.OutboxItemEntity
import dev.kinbridge.data.local.VoicePendingEntity
import dev.kinbridge.network.ConnectivitySnapshot
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.theme.*
import kotlinx.collections.immutable.*
import kotlinx.serialization.json.JsonObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class KinTab { PRESENCE, ALMANAC, STUDIO, SETTINGS }
enum class DialogueDetent { PEEK, HALF, FULL }
enum class AlmanacTab { DAYS, PAGES, MEMORIES, PEOPLE }
enum class StudioGroup { WAITING, RUNNING, DONE, ARCHIVED }

/** The pages of 设置, in the order of its list. The names are the only ones they have. */
enum class HousePage(val label: String) {
    HERSELF("人设与功能"),
    RHYTHM("作息与回复"),
    PLACE("场景与天气"),
    COLOUR("外观与材质"),
    CHATS("通道与语音"),
    RELAY("中继连接"),
    HEALTH("状态与休眠"),
    PHONE("后台保活与权限"),
    PRIVACY("数据同步与隐私"),
    COMPANION("陪伴设备");

    companion object {
        /** Without its switch the page of the companion devices is not there. */
        fun visible(isCompanionOn: Boolean): List<HousePage> = if (isCompanionOn) entries else entries - COMPANION
    }
}

@Immutable data class KinUiState(
    val selectedTab: KinTab = KinTab.PRESENCE,
    /** The page of 设置 one has gone into; null is its list. */
    val housePage: HousePage? = null,
    val presence: PresenceState = PresenceState(),
    val dialogue: DialogueState = DialogueState(),
    val almanac: AlmanacState = AlmanacState(),
    val studio: StudioState = StudioState(),
    val settings: SettingsState = SettingsState(),
    val connectivity: ConnectivitySnapshot = ConnectivitySnapshot(),
    val error: String? = null,
    val now: NowState = NowState(),
    val days: DaysState = DaysState(),
    val shelf: ShelfState = ShelfState(),
    val memory: MemoryState = MemoryState(),
    val people: PeopleState = PeopleState(),
    val work: WorkState = WorkState(),
    val house: HouseState = HouseState(),
    /** What was just done and can still be taken back, the latest last. */
    val offers: ImmutableList<Offer> = persistentListOf(),
    /** What is on its way to the host, by what it is done to; [dev.kinbridge.ui.actions.Slow] names what takes long enough to be shown. */
    val busy: ImmutableSet<String> = persistentSetOf(),
)

/**
 * [text] stands beside 撤销 until the clock says [until]. [about] is the thing it was done to; [isOnTheSpot] means that the thing itself says so,
 * and the shell keeps quiet.
 */
@Immutable data class Offer(val id: Long, val text: String, val until: Long, val about: String = "", val isOnTheSpot: Boolean = false)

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
enum class ToolStepStatus { RUNNING, DONE, ERROR }

@Immutable data class ToolStepUi(
    val id: String?, val name: String, val summary: String, val status: ToolStepStatus,
    val count: Int? = null, val detail: Verbatim? = null,
)

@Immutable data class ChatTurnUi(
    val id: String, val role: String, val text: String, val status: String,
    val sessionSeq: Long? = null, val createdAtMs: Long? = null, val requestId: String? = null,
    /** Where the host keeps it: needed for everything about its memories. Missing until it has been read back. */
    val message: Ref? = null, val session: Ref? = null,
    /** 她想了想温室的事: what she reached for before she answered. */
    val did: String? = null,
    val kind: String? = null, val blocksJson: String? = null, val attachmentsJson: String? = null,
    val toolSteps: ImmutableList<ToolStepUi> = persistentListOf(),
)
internal fun DialogueState.atDetent(next: DialogueDetent) = copy(detent = next)
internal fun DialogueState.leaveWhisper(clear: Boolean) = copy(
    includeMood = if (clear) true else includeMood, shutterActive = false, shutterSending = false,
    shutterMessages = if (clear) persistentListOf() else shutterMessages, shutterStreaming = "",
)

@Immutable data class ShutterTurnUi(val role: String, val text: String, val wire: String = text)
@Immutable data class SpanUi(val start: Int, val end: Int, val sourceId: String)
@Immutable data class ProvenanceUi(
    val sessionSeq: Long, val litFrom: ImmutableList<EntryUi>, val spans: ImmutableList<SpanUi>,
    val canExclude: Boolean, val canDelete: Boolean,
)
@Immutable data class DialogueState(
    val detent: DialogueDetent = DialogueDetent.PEEK,
    /** What another page brings up, in a sentence of its own. The field takes it over and sets it back. */
    val broughtUp: String? = null,
    val messages: ImmutableList<ChatTurnUi> = persistentListOf(),
    val loadingOlder: Boolean = false, val hasMoreOlder: Boolean = true,
    val sending: Boolean = false, val streamingText: String = "",
    /** What she is reaching for while the answer is still being written. */
    val doing: String? = null,
    /** Which conversation this is, for turns that do not say it themselves. */
    val session: Ref? = null,
    val includeMood: Boolean = true,
    val shutterActive: Boolean = false, val shutterSending: Boolean = false, val shutterMessages: ImmutableList<ShutterTurnUi> = persistentListOf(),
    val shutterStreaming: String = "", val voiceActive: Boolean = false, val voiceRecording: Boolean = false,
    val voicePendingList: ImmutableList<VoicePendingEntity> = persistentListOf(),
    val voiceTranscript: String? = null, val speech: FilePreviewUi? = null,
    val provenanceSheet: ProvenanceUi? = null, val outboxFailures: ImmutableList<OutboxItemEntity> = persistentListOf(),
    val recalled: Recalled? = null,
)

// A dated piece of writing, calendar event or memory. Keep route-specific metadata for detail views.
@Immutable data class ImpressionSuggestionUi(
    val id: String = "", val action: String = "update", val suggestedText: String = "",
    val suggestedBucket: String = "", val reason: String = "", val createdAt: String? = null,
)
@Immutable data class ImpressionRefreshUi(
    val running: Boolean = false, val hasMore: Boolean = false, val batchesRun: Int = 0,
    val failedReason: String? = null, val message: String? = null, val done: Boolean = false, val summary: String? = null,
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
    val roomDraft: String = "", val conflictRequestId: String? = null,
    val watchServiceActive: Boolean = false, val loadingOlderRoom: Boolean = false, val launchDraft: String = "",
) {
    fun canAlwaysAllow(approval: StudioApprovalUi): Boolean =
        selectedTaskId == approval.taskId && !roomTainted && approval.canAlwaysAllow &&
            pendingApprovals.any { it.id == approval.id && it.taskId == selectedTaskId && it.canAlwaysAllow } &&
            tasks.any { it.id == selectedTaskId && !it.tainted && !it.highRisk && it.taskScopeAllowed }
}
@Immutable data class WeatherSettingsUi(
    val provider: String = "", val apiHost: String = "", val authMode: String = "",
    val kid: String = "", val sub: String = "", val iss: String = "",
    val hasPrivateKey: Boolean = false, val hasApiKey: Boolean = false, val keySource: String? = null, val testResult: String? = null,
) {
    val hasSecret get() = if (authMode.equals("apikey", true)) hasApiKey else hasPrivateKey
}
@Immutable data class SettingsState(
    val baseUrl: String = "", val phoneToken: String = "", val tlsPin: String = "", val testResult: String? = null,
    val fontPack: FontPack = FontPack.SUNNY,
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

// The models below hold only what a person can use: words, times and measures. Whatever cannot be said is absent.

/** An address for requests: an id, a path, a cursor. Never words, so no screen shows it. */
@Immutable data class Ref(val raw: String)

/** Text shown exactly as it is, in the code face, and only where a person asked to see it: a command, a program's output. */
@Immutable data class Verbatim(val text: String)

/** Someone who works in the studio, Kin among them. [letter] is printed in the glass of whoever has no sign. */
@Immutable data class Helper(val ref: Ref, val name: String, val letter: String)

/** A file as a person thinks of it. The name is the file's own; what it is, is said by [kind]. */
@Immutable data class WorkFile(val ref: Ref, val name: String, val kind: FileKind)
enum class FileKind { PATCH, DOCUMENT, SHEET, DATA, PICTURE, PAGE, SLIDES, CODE, SOUND, VIDEO, ARCHIVE, LOG, OTHER }

// 此刻

@Immutable data class NowState(
    val feeling: String? = null,
    val undertone: String? = null,
    /** How often her heart beats in a minute; null while she keeps no rhythm. [phase] is the part of the day it is for her. */
    val pulse: Int? = null,
    val phase: String? = null,
    val thought: Thought? = null,
    /** Every line of her mood, in the host's order; [moodGroups] holds the same lines under their headings. */
    val moods: ImmutableList<MoodLine> = persistentListOf(),
    val moodGroups: ImmutableList<MoodGroup> = persistentListOf(),
    val nextThought: Long? = null,
    val reachedOut: Long? = null,
    val wentOut: Long? = null,
    val newWish: Long? = null,
    val beats: ImmutableList<Beat> = persistentListOf(),
    val resting: Boolean = false,
    val bored: Boolean = false,
    val you: OwnerReading? = null,
    val moodDetails: ImmutableList<String> = persistentListOf(),
    val sky: SkyNow? = null,
) {
    val moodSentence get() = Words.moodLine(moods)
    /** The lines furthest from her usual, for the card. */
    fun strongest(count: Int = 4): List<MoodLine> = moods.sortedByDescending { it.distance }.take(count)
}

@Immutable data class Thought(val text: String, val at: Long?)

/** One reading of her mood, 0 to 100, beside what is usual for her. */
@Immutable data class MoodLine(val key: Ref, val name: String, val value: Int, val usual: Int?, val because: String?) {
    val distance get() = usual?.let { kotlin.math.abs(value - it) } ?: 0
}
@Immutable data class MoodGroup(val name: String, val lines: ImmutableList<MoodLine>)

/** What goes on in her on its own from time to time. [waits] says why it is held up, [rest] how it stands otherwise. */
@Immutable data class Beat(val lane: Lane, val running: Boolean, val done: Long?, val waits: String?, val rest: String?)
enum class Lane { REVIEW, DAILY, ENRICHMENT, PREPARATION }

enum class OwnerAxisName { ENERGY, COMPANY, LOAD }
enum class OwnerBand { LOW, STEADY, HIGH }
@Immutable data class OwnerAxis(
    val axis: OwnerAxisName, val value: Int?, val usual: Int?, val band: OwnerBand?,
    val reasons: ImmutableList<String>, val yourWord: Boolean,
)
/** How you seem to be. [learning] while there is not enough to go by; [resting] once you asked not to be read today. */
@Immutable data class OwnerReading(
    val axes: ImmutableList<OwnerAxis>, val sentence: String?, val learning: Boolean, val resting: Boolean,
    /** So many days she compares today with. Null while she is still getting to know you. */
    val comparedDays: Int? = null, val at: Long? = null,
)

@Immutable data class SkyNow(
    val place: String?, val near: String?, val weather: WeatherSlug?, val weatherName: String?, val temp: Double?,
    val feelsLike: Double?, val hours: ImmutableList<SkyHour>, val warnings: ImmutableList<SkyWarning>, val old: Boolean,
    val lat: Double?, val lon: Double?,
)
@Immutable data class SkyHour(val at: Long, val hour: Float, val weather: WeatherSlug?, val weatherName: String?, val temp: Double?, val rain: Int?, val wind: Double? = null)
enum class WarningColour { BLUE, YELLOW, ORANGE, RED }
@Immutable data class SkyWarning(val text: String, val colour: WarningColour?, val until: Long?)

// 日历册 › 日子

@Immutable data class DaysState(
    val items: ImmutableList<DayItem> = persistentListOf(),
    val routines: ImmutableList<Routine> = persistentListOf(),
    val cycles: ImmutableList<Cycle> = persistentListOf(),
    val plans: ImmutableList<Plan> = persistentListOf(),
    val wishes: ImmutableList<Wish> = persistentListOf(),
    val worries: ImmutableList<Worry> = persistentListOf(),
    val stories: ImmutableMap<LocalDate, DayStory> = persistentMapOf(),
    val recipients: ImmutableList<Recipient> = persistentListOf(),
    val incomplete: Boolean = false,
)

enum class DayKind {
    REMINDER, ROUTINE, DAILY, CYCLE, HELD, WAITING, LETTER, DARKROOM, REVIEW, STEP, PLAN, WORK, WISH, PROMISE, SENT, DIARY, DREAM, OUTING, CREATION,
    SPAN, ANNIVERSARY,
}
enum class Author { YOU, KIN }

/** What a change to an entry has to name. Each kind of entry has its own. */
@Immutable data class DayHandles(
    val daily: Ref? = null, val reminder: Ref? = null, val span: Ref? = null, val schedule: Ref? = null, val cycle: Ref? = null,
)
/** What an entry about a cycle is about. Its words depend on the day they are read from, so they are not kept here. */
@Immutable data class CycleNote(val name: String, val isPeriod: Boolean, val expected: LocalDate?)
/** An entry of the calendar. [idle] when it will not happen this time: skipped, paused or without effect. */
@Immutable data class DayItem(
    val ref: Ref, val kind: DayKind?, val title: String, val start: Long?, val end: Long?, val allDay: Boolean,
    val done: Boolean = false, val author: Author? = null, val remindBefore: Int? = null, val forWhom: String? = null, val forHerself: Boolean = false,
    val note: String? = null, val idle: Boolean = false, val cycle: CycleNote? = null, val handles: DayHandles = DayHandles(),
    /** For whom, to send it back; [forWhom] is the name. */
    val whom: Ref? = null,
) {
    /** The title as it reads on [day]: 生理期大概后天来 counts from there. */
    fun titleOn(day: LocalDate): String = cycle?.let { Words.cycleNews(it, day) } ?: title
}
@Immutable data class Recipient(val ref: Ref, val name: String, val isGroup: Boolean)

/** [frozen] while she rests: it is still on, but does not ring. */
@Immutable data class Routine(
    val ref: Ref, val title: String, val rhythm: String?, val next: Long?, val forWhom: String?, val on: Boolean, val skipped: Boolean, val frozen: Boolean,
    val whom: Ref? = null,
    /** The rhythm as one sets it. Null for one that only she can write, which then stays as it is. */
    val beat: Beats? = null,
)
/** Every day at [at], or on some [days] of the week. */
@Immutable data class Beats(val at: LocalTime, val days: ImmutableSet<DayOfWeek> = persistentSetOf())

/** Something that comes round, above all a period; other rounds, such as a check-up, use the same ring. */
@Immutable data class Cycle(
    val ref: Ref, val name: String, val isPeriod: Boolean, val history: ImmutableList<LocalDate> = persistentListOf(), val next: LocalDate? = null,
    val from: LocalDate? = null, val to: LocalDate? = null, val length: Int = 0, val usual: Int = length, val lasts: Int? = null,
    val resting: Boolean = false, val unconfirmed: Boolean = false, val note: String? = null, val forWhom: String? = null,
    /** How many days ahead you want to hear of it; null leaves it to her. */
    val leadDays: Int? = null, val remindAt: String? = null, val doubt: Int? = null,
    val whom: Ref? = null,
) {
    val last get() = history.lastOrNull()
    /** 前后差两天: how far the expected day may be off. */
    val spread get() = (if (next == null || to == null) doubt else ChronoUnit.DAYS.between(next, to).toInt())?.takeIf { it > 0 }
    /** Finished rounds, the latest first. */
    val rounds get() = history.zipWithNext { start, end -> CycleRound(start, ChronoUnit.DAYS.between(start, end).toInt()) }.reversed()

    /** How many days it stays once it has come; only a period does. */
    val stays get() = if (isPeriod) maxOf(1, lasts ?: 1) else 0
    /** The days it may come next, counted like [day]: 27..31. They may run on past [length]. */
    val expected: IntRange? get() {
        val start = last?.takeUnless { resting } ?: return null
        fun count(date: LocalDate) = ChronoUnit.DAYS.between(start, date).toInt() + 1
        return count(from ?: next ?: return null)..count(to ?: next ?: return null)
    }

    /** The number in the middle of the ring, counted from the last start, which is day 1. */
    fun day(today: LocalDate): Int? = if (resting || isForgotten(today)) null else dayFrom(today)
    private fun dayFrom(today: LocalDate): Int? = last?.let { (ChronoUnit.DAYS.between(it, today) + 1).toInt() }?.takeIf { it > 0 }
    /** Later than this it is more likely that nobody wrote it down. Then nothing is counted any more. */
    fun isForgotten(today: LocalDate): Boolean = (daysLate(today) ?: 0) > FORGOTTEN
    /** The how-manieth day of a period today is, while it is here. */
    fun hereDay(today: LocalDate): Int? = if (resting) null else dayFrom(today)?.takeIf { it <= stays }
    /** The last day it stays, as far as one knows how long it does. */
    fun staysUntil(): LocalDate? = last?.let { start -> lasts?.let { start.plusDays(it - 1L) } }
    fun daysUntil(today: LocalDate): Int? = next?.let { ChronoUnit.DAYS.between(today, it).toInt() }
    /** How many days it is late, once the days it may fall on are over. */
    fun daysLate(today: LocalDate): Int? {
        val ahead = daysUntil(today)?.takeIf { it < 0 && !resting && hereDay(today) == null } ?: return null
        return if (unconfirmed || today > (to ?: next)) -ahead else null
    }
    /** Close enough to stand right under the day's plans. */
    fun isNear(today: LocalDate): Boolean = day(today) != null && (hereDay(today) != null || daysUntil(today)?.let { it <= 7 } == true)

    /** The day it began if today is the how-manieth day: what dragging the light asks about. */
    fun startIf(today: LocalDate, day: Int): LocalDate = today.minusDays(day - 1L)

    private companion object { const val FORGOTTEN = 14 }
}
@Immutable data class CycleRound(val start: LocalDate, val days: Int)

/** [held] says what keeps a step from beginning. */
@Immutable data class PlanStep(val ref: Ref, val text: String, val done: Boolean, val notBefore: Long?, val held: String?)
@Immutable data class Plan(val ref: Ref, val title: String, val goal: String?, val resting: Boolean, val steps: ImmutableList<PlanStep>)
enum class WishKind { MAKE, FIND_OUT, REACH_OUT }
enum class WishState { WANTED, WAITING, UNDER_WAY }
@Immutable data class Wish(val ref: Ref, val title: String, val text: String?, val kind: WishKind?, val state: WishState?)
@Immutable data class Worry(val ref: Ref, val title: String, val text: String?)

/** A day as it went: her ups and downs, and what happened. */
@Immutable data class DayStory(
    val date: LocalDate, val moods: ImmutableList<DayMood>, val moments: ImmutableList<DayMoment>, val weather: ImmutableList<SkyHour>,
)
/** Her mood at one hour. [lift] from -1, low, to 1, high; [stir] from 0, calm, to 1. */
@Immutable data class DayMood(
    val at: Long, val hour: Float, val feeling: String?, val undertone: String?, val lingering: String?,
    val lift: Float?, val stir: Float?, val energy: Int?,
)
@Immutable data class DayMoment(
    val ref: Ref, val kind: DayKind?, val title: String, val text: String?, val at: Long?, val hour: Float, val done: Boolean?,
    /** What it tells of, for example a task of the studio. */
    val source: Ref? = null,
)

/** A mark on the ring of the bead: filled for what is done, hollow for what is still to come. */
@Immutable data class RingMark(val ref: Ref, val hour: Float, val done: Boolean, val title: String, val kind: DayKind?)
@Immutable data class ComingUp(val next: DayItem?, val today: ImmutableList<DayItem>, val later: ImmutableList<DayItem>)

// 日历册 › 书页

@Immutable data class ShelfState(
    val creations: ImmutableList<Creation> = persistentListOf(),
    val outings: ImmutableList<Outing> = persistentListOf(),
    val outNow: ImmutableList<OutingNow> = persistentListOf(),
    val exploring: ExploreHabits? = null,
    val stickers: ImmutableList<Sticker> = persistentListOf(),
    val diary: ImmutableList<DiaryPage> = persistentListOf(),
    val diaryTakesReplies: Boolean = false,
    val diaryCursor: String? = null,
    val letters: ImmutableList<Letter> = persistentListOf(),
    val dreams: ImmutableList<Dream> = persistentListOf(),
    val notes: ImmutableList<WindowNote> = persistentListOf(),
    val traits: ImmutableList<Trait> = persistentListOf(),
    val hunches: ImmutableList<Hunch> = persistentListOf(),
    val glimpse: ImmutableList<Paper> = persistentListOf(),
)
enum class PageKind { CREATION, OUTING, STICKER, DIARY, LETTER, DREAM, NOTE, TRAIT }

/** Any sheet on the shelf, as it lies there before it is opened. */
@Immutable data class Paper(val ref: Ref, val kind: PageKind, val title: String?, val text: String?, val at: Long?)

@Immutable data class Creation(
    val ref: Ref, val title: String, val aim: String?, val text: String?, val at: Long?, val files: ImmutableList<WorkFile>,
)
enum class OutingKind { WANDER, MAKE }
enum class OutingEnd { DONE, PARTLY, STOPPED, FAILED }
@Immutable data class OutingNow(val kind: OutingKind, val title: String?, val since: Long?)
/** Something she brought back from outside. */
@Immutable data class Outing(val ref: Ref, val title: String, val text: String?, val at: Long?, val end: OutingEnd?)
enum class OutingPace { BY_MOOD, SELDOM, SOMETIMES, OFTEN }
enum class Cadence { WAITING, READY }
@Immutable data class ExploreHabits(
    val resting: Boolean, val directions: ImmutableList<String>, val pace: OutingPace?, val gapMinutes: Int?,
    val interests: ImmutableList<String>, val cadence: Cadence?, val next: Long?,
)
@Immutable data class Sticker(val ref: Ref, val name: String, val tags: ImmutableList<String>, val image: Ref, val moving: Boolean, val ratio: Float?)
@Immutable data class DiaryReply(val ref: Ref, val text: String, val at: Long?)
@Immutable data class DiaryPage(val ref: Ref, val title: String?, val text: String, val at: Long?, val replies: ImmutableList<DiaryReply>)
/** A letter for later. [sealedUntil] while it is shut; [text] only once it was opened here. */
@Immutable data class Letter(
    val ref: Ref, val isDiary: Boolean, val hint: String?, val written: Long?, val sealedUntil: Long?, val opened: Long?, val text: String?,
)
@Immutable data class Dream(val ref: Ref, val text: String, val at: Long?)
@Immutable data class WindowNote(val ref: Ref, val text: String, val at: Long?)
enum class TraitState { SETTLED, FORMING, UNSURE }
@Immutable data class Trait(val ref: Ref, val text: String, val state: TraitState?, val at: Long?, val revision: Int? = null, val retired: Boolean = false)
/** Something she expects to happen, and until when it will show. */
@Immutable data class Hunch(val ref: Ref, val text: String, val until: Long?, val past: Boolean)

// 日历册 › 记忆

@Immutable data class MemoryState(
    val found: ImmutableList<Memory> = persistentListOf(),
    val topics: ImmutableList<Topic> = persistentListOf(),
    val threads: ImmutableList<EventThread> = persistentListOf(),
    val wechat: ImmutableList<WeChatEvent> = persistentListOf(),
    val wechatLink: WeChatLink? = null,
    val elsewhere: ImmutableList<ElsewhereTurn> = persistentListOf(),
    val tidyUp: TidyUp? = null,
    val nextThreads: Int? = null,
    val nextWeChat: Int? = null,
    val refresh: Int = 0,
)
/** [from] is who said it, or what it rests on when nobody did: 梦里的, 她猜的. */
@Immutable data class Memory(
    val ref: Ref, val text: String, val at: Long?, val from: String?, val treasured: Boolean, val quiet: Boolean, val kind: Ref?,
)
@Immutable data class Topic(val ref: Ref, val title: String, val count: Int?, val at: Long?)
/** Something that took several goes to be said: how it went, what was settled, what is open. */
@Immutable data class EventThread(
    val ref: Ref, val title: String, val text: String?, val began: Long?, val at: Long?,
    val course: ImmutableList<String>, val settled: ImmutableList<String>, val open: ImmutableList<String>,
    val revision: Int? = null,
)
enum class WeChatState { ONGOING, WAITING, SETTLED, AWAY }
@Immutable data class WeChatNote(val at: Long?, val text: String, val chat: String?)
@Immutable data class WeChatEvent(
    val ref: Ref, val title: String, val text: String?, val state: WeChatState?, val decided: ImmutableList<String>,
    val open: ImmutableList<String>, val files: ImmutableList<WorkFile>, val chats: ImmutableList<String>,
    val began: Long?, val at: Long?, val notes: ImmutableList<WeChatNote>,
    val revision: Int? = null,
)
@Immutable data class WeChatLink(
    val on: Boolean, val ready: Boolean, val busy: Boolean, val seenAt: Long?, val openChats: Int?, val ongoing: Int?, val troubled: Boolean,
)
@Immutable data class ElsewhereTurn(val ref: Ref, val text: String, val at: Long?, val byKin: Boolean, val app: String?, val arrived: Boolean)
enum class TidyReason { EXPIRED, SAME, ALIKE }
@Immutable data class TidyItem(val ref: Ref, val text: String, val why: TidyReason?, val back: Ref? = null, val archivedAt: Long? = null, val truncated: Boolean = false)
/** What tonight's tidying would do, before anything is done. Once it [ran], [letGo] is what was put away: each has a [TidyItem.back]. */
@Immutable data class TidyUp(val looked: Int, val letGo: ImmutableList<TidyItem>, val merged: ImmutableList<String>, val ran: Boolean = false,
    val archiveTotal: Int = letGo.size, val hasMore: Boolean = false, val nextOffset: Int = letGo.size)

/** What she had in mind when she wrote one answer: what she used for it, and what came to mind beside it. */
enum class RecallTier { USED, BESIDE }
@Immutable data class RecalledMemory(
    val memory: Memory, val tier: RecallTier?, val leftOut: Boolean, val mayCorrect: Boolean, val mayQuiet: Boolean, val mayForget: Boolean, val mayLeaveOut: Boolean,
)
@Immutable data class RecalledSpan(val start: Int, val end: Int, val memory: Ref)
@Immutable data class Recalled(
    val turn: Long, val memories: ImmutableList<RecalledMemory>, val spans: ImmutableList<RecalledSpan>,
    val session: Ref? = null, val message: Ref? = null,
)

// 日历册 › 人物

@Immutable data class PeopleState(
    val people: ImmutableList<Person> = persistentListOf(),
    val groups: ImmutableList<PeopleGroup> = persistentListOf(),
    val strangers: ImmutableList<Stranger> = persistentListOf(),
    val impressions: ImmutableMap<String, ImpressionCard> = persistentMapOf(),
    val reach: ImmutableMap<String, Reach> = persistentMapOf(),
    val rules: ContactRules? = null,
    /** The page as the host sent it: people and groups are saved as a whole, with everything the phone does not know. */
    val directory: Directory? = null,
    val deliveries: ImmutableList<Delivery> = persistentListOf(),
)
/** Not for reading: only the way back to the host. */
@Immutable class Directory(internal val people: List<JsonObject>, internal val groups: List<JsonObject>)
@Immutable data class Account(val app: String, val ref: Ref)
/** What Kin calls [who] when she speaks with this person. */
@Immutable data class Calling(val who: Ref, val name: String)
/** [name] is the one to edit; on the page you are 你, which [Words.personName] says. */
@Immutable data class Person(
    val ref: Ref, val name: String, val isYou: Boolean, val isOwner: Boolean, val mayReachOut: Boolean,
    val nicknames: ImmutableList<String>, val accounts: ImmutableList<Account>, val calls: ImmutableList<Calling> = persistentListOf(),
    /** Somebody has told what they are called; otherwise [name] only stands for them. */
    val isNamed: Boolean = true,
)
@Immutable data class PeopleGroup(
    val ref: Ref, val name: String, val mayJoinIn: Boolean, val accounts: ImmutableList<Account>, val isNamed: Boolean = true,
)
@Immutable data class Stranger(val ref: Ref, val name: String?, val app: String?, val isGroup: Boolean, val at: Long?, val appRef: Ref? = null)

enum class ImpressionGroup { KNOWN, LIKES, DATES, LATELY }
/** How she would like to change an impression. When it [retires] she would drop it. */
@Immutable data class ImpressionChange(
    val ref: Ref?, val retires: Boolean, val text: String?, val group: ImpressionGroup?, val because: String?, val at: Long?,
)
@Immutable data class Impression(
    val ref: Ref, val group: ImpressionGroup, val text: String, val on: LocalDate?, val until: LocalDate?, val at: Long?,
    val change: ImpressionChange?,
)
@Immutable data class ImpressionCard(val items: ImmutableList<Impression>, val tidiedAt: Long?, val waiting: Boolean, val summary: String? = null) {
    fun of(group: ImpressionGroup) = items.filter { it.group == group }
}
enum class ReachReason {
    OFF, PROACTIVE_OFF, NOT_ACQUAINTED, QUIET_HOURS, ASKED_TO_WAIT, WAITING_FOR_REPLY, JUST_TALKED, ENOUGH_TODAY, PAUSED, NOTHING_TO_SAY,
    STILL_THINKING, ON_ITS_WAY, LET_IT_BE, LISTENING, NOTHING_NEW, NOT_WRITTEN, THEY_SPOKE,
}
/** Whether she may speak first to someone. [left] is how often she still may today; [clock] the place whose day and nights count. */
@Immutable data class Reach(
    val allowed: Boolean = true, val why: ReachReason? = null, val left: Int? = null, val isGroup: Boolean = false, val failed: Boolean = false,
    val last: Long? = null, val app: String? = null, val waitsUntil: Long? = null, val clock: ZoneId? = null,
)
@Immutable data class ContactRules(
    val on: Boolean, val quietFrom: Float?, val quietTo: Float?, val perDay: Int?, val gapMinutes: Int?, val waitsForReply: Boolean,
    val clock: ZoneId? = null,
)
enum class DeliveryKind { REPLY, CONTACT, CHIME, RELAY, REMINDER, NOTICE }
enum class DeliveryState { ARRIVED, WAITING, UNSURE, REVIEW, FAILED, CALLED_OFF, TAKEN_BACK }
@Immutable data class Delivery(
    val ref: Ref, val kind: DeliveryKind?, val to: String, val text: String?, val app: String?, val at: Long?, val state: DeliveryState?,
    val notBefore: Long?, val checkAt: Long?,
)

// 工作室

@Immutable data class WorkState(
    val tasks: ImmutableList<WorkTask> = persistentListOf(),
    val quotas: ImmutableMap<String, Quota> = persistentMapOf(),
    val room: Room? = null,
    /** Whom one can ask; null until it was read. */
    val crew: Crew? = null,
    /** The folders tasks have worked in, the latest first: where a new one may work as well. */
    val places: ImmutableList<Place> = persistentListOf(),
    /** So many of the tasks are asked for, the newest first; [hasMore] tells whether there are older ones. */
    val upTo: Int = PAGE, val hasMore: Boolean = false,
) {
    fun of(group: TaskGroup) = tasks.filter { it.group == group }
    /** The one task worth a wave on the first page. */
    val foremost get() = tasks.firstOrNull { it.group == TaskGroup.NEEDS_YOU } ?: tasks.firstOrNull { it.group == TaskGroup.UNDER_WAY }
    /** The number on the studio's tab. */
    val waiting get() = of(TaskGroup.NEEDS_YOU).size

    companion object { const val PAGE = 30 }
}
/** A folder on the computer at home, by the name people give it. */
@Immutable data class Place(val ref: Ref, val name: String)
@Immutable data class Crew(
    val helpers: ImmutableList<CrewMember>,
    /** Whether several may work together at all. */
    val together: Boolean,
    /** Whether each gets a copy of the folder of its own unless one says otherwise. */
    val apart: Boolean,
    val version: Int?,
    /** Whether what is private is covered before anything goes out to a helper. */
    val veiled: Boolean = false,
)
@Immutable data class CrewMember(val helper: Helper, val ready: Boolean, val tier: Tier?)
enum class TaskGroup { NEEDS_YOU, UNDER_WAY, DONE, AWAY }
enum class TaskState { RUNNING, DONE, STOPPED, FAILED, CUT_OFF }
/** The colour of a task's dot: it waits for you, light runs through it, it went wrong, it is done, it is still. */
enum class TaskTone { WARM, LIVE, BAD, DONE, STILL }

/** A helper at work. [says] is the whole line: AGY 正在验证这个补丁. */
@Immutable data class Busy(val helper: Helper, val says: String, val since: Long?, val active: Long?, val run: Ref? = null)
@Immutable data class BlindBatch(val ref: Ref, val seats: Int, val written: Int, val sealed: Boolean)
@Immutable data class AllowRule(val ref: Ref, val text: String)
/** A request for your nod. [command] is what would really run; [consequence] what that means. [mayAllowForTask] only where the host offers it; [asksEachTime] where it is certain that this has to be asked every time. */
@Immutable data class Approval(
    val ref: Ref, val task: Ref, val by: Helper?, val text: String, val consequence: String?, val command: Verbatim?,
    val mayAllowForTask: Boolean, val asksEachTime: Boolean = !mayAllowForTask,
    /** [text] says enough. Otherwise [command] stands open from the beginning. */
    val isTold: Boolean = true,
)
/** [text] is missing while only the hot screen has told of it. */
@Immutable data class Question(val ref: Ref, val task: Ref, val by: Helper, val text: String?, val asksFor: Tier?)

@Immutable data class WorkTask(
    val ref: Ref, val title: String, val state: TaskState,
    val away: Boolean = false, val confidential: Boolean = false, val takenBack: Boolean = false,
    val since: Long? = null, val ended: Long? = null,
    /** How far it has come, 0 to 1, where that can really be told. */
    val measure: Float? = null,
    val helpers: ImmutableList<Helper> = persistentListOf(), val seats: ImmutableList<Seat> = persistentListOf(),
    val busy: ImmutableList<Busy> = persistentListOf(), val progress: String? = null, val rethinking: Boolean = false,
    val approvals: ImmutableList<Approval> = persistentListOf(),
    /** How many nods it waits for, when only their number is known. */
    val nods: Int = 0,
    val questions: ImmutableList<Question> = persistentListOf(),
    val batches: ImmutableList<BlindBatch> = persistentListOf(),
    /** The round of separate answers that is being written now. */
    val blind: BlindBatch? = null,
    val files: ImmutableList<WorkFile> = persistentListOf(), val rules: ImmutableList<AllowRule> = persistentListOf(),
    val result: String? = null, val gist: String? = null,
    /** How the result fared when it was checked, and how often it was sent back. */
    val check: Check? = null, val sentBack: Int = 0,
    /** Which start of the task this is. Every request names it, so that none reaches a later one by mistake. */
    val generation: Int = 1,
    val configVersion: Int? = null,
    /** 在「greenhouse-pi」里做 */
    val where: String? = null,
    /** Several helpers around one table: then a word can be meant for one of them. */
    val together: Boolean = false,
) {
    val running get() = state == TaskState.RUNNING
    val sealed get() = batches.find { it.sealed }
    val needsYou get() = !away && (approvals.isNotEmpty() || nods > 0 || questions.isNotEmpty() || sealed != null)
    val group get() = when {
        away -> TaskGroup.AWAY
        needsYou -> TaskGroup.NEEDS_YOU
        running -> TaskGroup.UNDER_WAY
        else -> TaskGroup.DONE
    }
    val tone get() = when {
        needsYou -> TaskTone.WARM
        state == TaskState.FAILED || state == TaskState.CUT_OFF || objection != null -> TaskTone.BAD
        running -> TaskTone.LIVE
        state == TaskState.DONE -> TaskTone.DONE
        else -> TaskTone.STILL
    }
    /** What the check still has against a task that says it is done. */
    val objection get() = check.takeIf { state == TaskState.DONE && it != Check.PASSED }
    /** Where it stands, in one sentence. */
    val line get() = Words.taskSays(this)
}

enum class Check { PASSED, NEEDS_CHANGES, CLASHED, FAILED, CUT_SHORT }

enum class Tier { ASK_YOU, ASK_KIN, FREE_HERE, FREE }
/** What a helper has left of its allowance, 0 to 1, for the ring around its glass; when it is [usedUp], [back] is when it returns. */
@Immutable data class Quota(
    val left: Float?, val usedUp: Boolean = false, val back: Long? = null, val limit: QuotaLimit? = null, val windows: ImmutableList<QuotaWindow> = persistentListOf(),
)
enum class QuotaLimit { TOO_OFTEN, USED_UP }
/** One allowance among several, such as that of a week. */
@Immutable data class QuotaWindow(val span: String, val left: Float, val back: Long?)
/** A helper in one task. */
@Immutable data class Seat(
    val helper: Helper, val leads: Boolean = false, val tier: Tier? = null, val quota: Quota? = null, val busy: Busy? = null,
    val rev: Int = 0,
)

@Immutable data class Room(
    val task: Ref,
    val generation: Int? = null,
    val events: ImmutableList<RoomEvent> = persistentListOf(),
    val opened: ImmutableSet<Ref> = persistentSetOf(),
    val sealed: ImmutableSet<Ref> = persistentSetOf(),
    val hasOlder: Boolean = false,
    val lastSeq: Int? = null,
    val firstSeq: Long? = null,
    val checkpoints: ImmutableList<Checkpoint> = persistentListOf(),
    /** What going back would change, and to which point that belongs. */
    val change: Change? = null, val changeTo: Ref? = null,
    /** The way out of having gone back: how it was just before. */
    val before: Ref? = null,
    val goal: Goal? = null,
    val recipes: ImmutableList<Recipe> = persistentListOf(),
    /** What the program of one stretch of work has written so far, and where the next page begins. */
    val output: Verbatim? = null, val outputOf: Ref? = null, val outputNext: Int? = null,
)
enum class RoomEventKind { SPEECH, STATUS, DECISION }
enum class AnswerEnd { IN, FAILED, LATE, STOPPED }
/** One thing said or done in the room. The words of a sealed answer stay out until the batch is opened. */
@Immutable data class RoomEvent(
    val seq: Long, val at: Long?, val kind: RoomEventKind, val by: Helper?, val byYou: Boolean, val to: Helper?, val text: String?,
    val batch: Ref? = null, val seats: Int? = null, val end: AnswerEnd? = null, val run: Ref? = null, val files: ImmutableList<WorkFile> = persistentListOf(),
    val decision: Decision? = null, val weave: Weave? = null,
    /** The earlier line this one answers, and who thinks so too. */
    val source: Long? = null, val agrees: ImmutableList<Helper> = persistentListOf(),
    val stepStatus: ToolStepStatus? = null, val rawDetail: Verbatim? = null,
)
enum class DecisionAnswer { YES, NO, ASKED_YOU }
@Immutable data class Decision(val byKin: Boolean, val answer: DecisionAnswer, val what: String?)

enum class Stance { AGREE, DIFFER, ALONE, OPEN }
/** Words from one answer that a claim rests on; [seq] finds the answer. */
@Immutable data class Quote(val by: Helper, val text: String, val seq: Long?)
@Immutable data class Claim(val ref: Ref, val stance: Stance?, val text: String, val by: ImmutableList<Helper>, val quotes: ImmutableList<Quote>)
/** Where the answers meet. */
@Immutable data class Weave(val batch: Ref?, val text: String?, val claims: ImmutableList<Claim>, val open: ImmutableList<String>)

/** The room from top to bottom: what was said, and each round of separate answers as one piece. */
@Immutable sealed interface RoomItem {
    val key: Ref
    @Immutable data class Line(val event: RoomEvent) : RoomItem { override val key get() = Ref("line-${event.seq}") }
    @Immutable data class Answers(
        val batch: Ref, val seats: Int, val sealed: Boolean, val answers: ImmutableList<RoomEvent>, val weave: Weave?,
    ) : RoomItem {
        override val key get() = Ref("answers-${batch.raw}")
        /** Everyone has written, so it may be opened. */
        val complete get() = answers.size >= seats
    }
}

@Immutable data class Checkpoint(val ref: Ref, val text: String, val at: Long?)
@Immutable data class Change(val files: Int, val added: Int, val removed: Int)
enum class GoalState { WORKING, RESTING, REACHED }
/** 一直做到…: what a task keeps at until it holds. [looked] is how often it was checked. */
@Immutable data class Goal(val text: String, val state: GoalState, val looked: Int, val because: String?, val atMost: Int? = null)
@Immutable data class Recipe(val ref: Ref, val title: String, val text: String?, val ready: Boolean)

// 设置

@Immutable data class HouseState(
    val health: Health? = null, val wechat: AppLink? = null, val feishu: AppLink? = null, val voice: Voice? = null, val pace: Pace? = null,
    /** What each pace stands for; one is sent with everything in it. */
    val rhythms: ImmutableMap<Pace, Rhythm> = persistentMapOf(),
    val features: ImmutableMap<Feature, Boolean> = persistentMapOf(),
    /** How she was asked to be, in your own words. */
    val character: Verbatim? = null,
    val answers: AnswerWay? = null,
    /** Whether she gets tired. */
    val tires: Boolean? = null,
)
@Immutable data class Rhythm(
    val settleSeconds: Double, val idleFrom: Double, val idleTo: Double, val quietAfter: Double, val gathers: Boolean, val thinksAfter: Double, val worriesFor: Double?,
)
enum class Feature { DREAMS, DIARY_REPLIES, LETTERS, ANNIVERSARIES, WINDOW_NOTES, CAREFUL_RECALL, IMPRESSIONS }
enum class AnswerWay { ALWAYS, AS_SHE_LIKES }
enum class VoiceTone { STELLA, TIDE }
enum class Pace { LIVELY, EVEN, SPARING, OWN }
enum class AppLink { CONNECTED, REACHABLE, CONNECTING, NEEDS_LOGIN, OFF, FAILED }
@Immutable data class Voice(val speaks: Boolean, val listens: Boolean, val tone: VoiceTone? = null, val hasDeepSeekKey: Boolean = false)
@Immutable data class Asleep(val since: Long?, val until: Long?)
@Immutable data class Trouble(val ref: Ref, val title: String, val text: String?, val advice: String?, val since: Long?)
/** How the house is. [busy], [replying] and [delivering] are what she is at this minute. */
@Immutable data class Health(
    val troubles: ImmutableList<Trouble> = persistentListOf(), val asleep: Asleep? = null, val looked: Long? = null,
    val recovered: ImmutableList<String> = persistentListOf(), val busy: Lane? = null, val replying: Boolean = false, val delivering: Boolean = false,
)
