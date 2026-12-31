package dev.kinbridge.ui.actions

import dev.kinbridge.ui.AnswerWay
import dev.kinbridge.ui.Feature
import dev.kinbridge.ui.Pace
import dev.kinbridge.ui.Rhythm
import dev.kinbridge.ui.VoiceTone
import dev.kinbridge.ui.answerWays
import dev.kinbridge.ui.featureKeys
import dev.kinbridge.ui.paces
import dev.kinbridge.ui.voiceTones
import kotlinx.serialization.json.*
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** What the phone may change of how Kin looks everywhere. What is null stays as it is. */
data class LookChange(
    val scene: String? = null, val followDate: Boolean? = null, val hour: Held<Float>? = null, val weather: Held<String>? = null, val motion: String? = null,
    val surface: String? = null, val fontPack: String? = null,
)
/** Held at a value, or, without one, let go again. */
data class Held<T>(val at: T?)

internal object HouseRequests {
    val appearance = reads("appearance")
    val health = reads("health")
    val rhythm = reads("rhythm")
    val settings = reads("settings")
    val talk = reads("talk")
    val channels = reads("channels")

    fun pace(pace: Pace, rhythm: Rhythm) = sends("rhythm") {
        put("interactionSettleSeconds", plain(rhythm.settleSeconds))
        put("idleMinMinutes", plain(rhythm.idleFrom))
        put("idleMaxMinutes", plain(rhythm.idleTo))
        put("idleQuietMinutes", plain(rhythm.quietAfter))
        put("coalesceDelivery", rhythm.gathers)
        put("enrichmentSettleMinutes", plain(rhythm.thinksAfter))
        put("concernStaleDays", rhythm.worriesFor?.let(::plain))
        put("preset", paces.entries.first { it.value == pace }.key)
    }
    fun feature(feature: Feature, on: Boolean) = sends("features") { put(featureKeys.entries.first { it.value == feature }.key, on) }
    fun character(text: String) = sends("persona") { put("text", text) }
    fun talk(answers: AnswerWay?, tires: Boolean?) = sends("talk/choices") {
        known("replyChoice", answers?.let { way -> answerWays.entries.first { it.value == way }.key })
        known("energy", tires)
    }
    fun tone(tone: VoiceTone) = voiceTones.entries.first { it.value == tone }.key
    /** Without a tone she falls silent. */
    fun voice(tone: VoiceTone?) = sends("channels/voice") {
        if (tone == null) put("clear", true) else {
            put("provider", "deepseek")
            put("voiceId", tone(tone))
        }
    }
    fun look(change: LookChange) = sends("appearance") {
        val glass = buildJsonObject {
            known("fontPack", change.fontPack)
            known("scene", change.scene)
            known("followDate", change.followDate)
            change.hour?.let { put("holdHour", it.at?.let(::plain)) }
            change.weather?.let { put("weatherOverride", it.at) }
            known("motion", change.motion)
        }
        if (glass.isNotEmpty()) put("livingGlass", glass)
        known("surface", change.surface)
    }
    val check = sends("health/check")
    private val instant = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
    /** Without an end she rests until somebody wakes her. */
    fun rest(until: Long?) = sends("health/freeze") {
        put("frozen", true)
        put("until", until?.let { instant.format(Instant.ofEpochMilli(it)) })
    }
    val wake = sends("health/freeze") { put("frozen", false) }
}
