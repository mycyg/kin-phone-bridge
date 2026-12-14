package dev.kinbridge.data

import android.content.Context
import android.content.SharedPreferences
import dev.kinbridge.ble.ToyType

class AppPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("kin_bridge_prefs", Context.MODE_PRIVATE)

    var toyType: ToyType
        get() = ToyType.fromWire(prefs.getString("toy_type", ToyType.SOSEXY.wireKey))
        set(value) = prefs.edit().putString("toy_type", value.wireKey).apply()

    var viotecDefaultMode: Int
        get() = prefs.getInt("viotec_default_mode", 1).coerceIn(1, 9)
        set(value) = prefs.edit().putInt("viotec_default_mode", value.coerceIn(1, 9)).apply()

    /** "mode" (verified mode+gear frames) or "strength" (0..255 slider frames) for generic intensity commands. */
    var viotecDriveStyle: String
        get() = if (prefs.getString("viotec_drive_style", "mode") == "strength") "strength" else "mode"
        set(value) = prefs.edit().putString("viotec_drive_style", if (value == "strength") "strength" else "mode").apply()

    var baseUrl: String
        get() = prefs.getString("base_url", "")?.trim().orEmpty()
        set(value) = prefs.edit().putString("base_url", value.trim().trimEnd('/')).apply()

    var phoneToken: String
        get() = prefs.getString("phone_token", "")?.trim().orEmpty()
        set(value) = prefs.edit().putString("phone_token", value.trim()).apply()

    var tlsPinSha256: String
        get() = prefs.getString("tls_pin_sha256", "")?.trim().orEmpty()
        set(value) = prefs.edit().putString("tls_pin_sha256", value.trim()).apply()

    var telemetryEnabled: Boolean
        get() = prefs.getBoolean("telemetry_enabled", true)
        set(value) = prefs.edit().putBoolean("telemetry_enabled", value).apply()

    var telemetryIntervalMin: Long
        get() = prefs.getLong("telemetry_interval_min", 15L).coerceIn(15L, 120L)
        set(value) = prefs.edit().putLong("telemetry_interval_min", value.coerceIn(15L, 120L)).apply()

    var includeBtAudioName: Boolean
        get() = prefs.getBoolean("include_bt_audio_name", true)
        set(value) = prefs.edit().putBoolean("include_bt_audio_name", value).apply()

    var enableWatchLiveHr: Boolean
        get() = prefs.getBoolean("enable_watch_live_hr", true)
        set(value) = prefs.edit().putBoolean("enable_watch_live_hr", value).apply()

    var capSuck: Int
        get() = prefs.getInt("cap_suck", 100).coerceIn(0, 100)
        set(value) = prefs.edit().putInt("cap_suck", value.coerceIn(0, 100)).apply()

    var capVibe: Int
        get() = prefs.getInt("cap_vibe", 100).coerceIn(0, 100)
        set(value) = prefs.edit().putInt("cap_vibe", value.coerceIn(0, 100)).apply()

    var capEms: Int
        get() = prefs.getInt("cap_ems", 40).coerceIn(0, 100)
        set(value) = prefs.edit().putInt("cap_ems", value.coerceIn(0, 100)).apply()

    var savedToyMac: String?
        get() = prefs.getString("saved_toy_mac", null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString("saved_toy_mac", value).apply()

    var savedToyName: String?
        get() = prefs.getString("saved_toy_name", null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString("saved_toy_name", value).apply()

    var blacklistedPackages: Set<String>
        get() = prefs.getStringSet("blacklisted_packages", DEFAULT_PRIVACY_BLACKLIST).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("blacklisted_packages", value.toSet()).apply()

    var lastTelemetrySyncMs: Long
        get() = prefs.getLong("last_telemetry_sync_ms", 0L)
        set(value) = prefs.edit().putLong("last_telemetry_sync_ms", value).apply()

    var lastTelemetryResult: String
        get() = prefs.getString("last_telemetry_result", "尚未同步").orEmpty()
        set(value) = prefs.edit().putString("last_telemetry_result", value).apply()

    fun isConfigured(): Boolean = baseUrl.startsWith("https://") && phoneToken.length >= 16

    companion object {
        val DEFAULT_PRIVACY_BLACKLIST: Set<String> = setOf(
            "com.eg.android.AlipayGphone",
            "com.unionpay",
            "com.icbc",
            "com.chinamworld.main",
            "com.cmbchina.ccd.pluto.cmbActivity",
            "cmb.pb",
            "com.x8bit.bitwarden",
            "com.onepassword.android",
            "keepass2android.keepass2android",
        )
    }
}
