package dev.kinbridge.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.kinbridge.ble.ToyType
import java.io.IOException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class LocationMode(val wireKey: String) {
    OFF("off"), COARSE("coarse"), FINE("fine");

    companion object {
        fun fromWire(raw: String?): LocationMode = entries.firstOrNull { it.wireKey == raw } ?: OFF
    }
}

private enum class Secret(val legacy: String, val encrypted: String) {
    PHONE_TOKEN("phone_token", "phone_token_enc"),
    TLS_PIN("tls_pin_sha256", "tls_pin_sha256_enc"),
}

private object KeystoreSecretStore {
    private const val ALIAS = "kin_bridge_prefs_aes_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    @Synchronized
    // Missing credentials are empty. Null means an existing encrypted value could not be opened.
    fun read(prefs: SharedPreferences, secret: Secret): String? {
        val name = secret.legacy
        val encrypted = prefs.getString(secret.encrypted, null)
        if (encrypted != null) {
            return runCatching {
                val bytes = Base64.getDecoder().decode(encrypted)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
                cipher.updateAAD(name.toByteArray())
                cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
            }.getOrNull()
        }
        val legacy = prefs.getString(name, null)?.trim() ?: return ""
        write(prefs, secret, legacy)
        return legacy
    }

    @Synchronized
    fun write(prefs: SharedPreferences, secret: Secret, value: String) {
        val name = secret.legacy
        val encryptedKey = secret.encrypted
        if (value.isEmpty()) {
            // Settings may be displaying an empty field while the keystore is unavailable.
            if (prefs.contains(encryptedKey) && read(prefs, secret).isNullOrEmpty()) return
            prefs.edit().remove(name).remove(encryptedKey).apply()
            return
        }
        val encrypted = runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            cipher.updateAAD(name.toByteArray())
            Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()))
        }.getOrNull()
        // Replace both keys in one edit so an interrupted migration cannot orphan the old value.
        if (encrypted != null) {
            prefs.edit().putString(encryptedKey, encrypted).remove(name).apply()
        } else if (prefs.getString(name, null) != value) {
            prefs.edit().putString(name, value).remove(encryptedKey).apply()
        }
    }
}

class AppPrefs internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("kin_bridge_prefs", Context.MODE_PRIVATE)
    )

    init {
        // Record the first decision even on a clean install, before ordinary settings are saved.
        if (!prefs.contains("companion_feature_enabled")) {
            val defaults = mapOf(
                "saved_toy_mac" to "", "saved_toy_name" to "", "toy_type" to ToyType.SOSEXY.wireKey,
                "viotec_default_mode" to 1, "viotec_drive_style" to "mode", "cap_suck" to 100, "cap_vibe" to 100, "cap_ems" to 40,
                "base_url" to "", Secret.PHONE_TOKEN.encrypted to "", Secret.PHONE_TOKEN.legacy to "",
                "telemetry_enabled" to true, "telemetry_interval_min" to 15L, "enable_watch_live_hr" to true,
                "include_bt_audio_name" to true, "shareHeartRate" to false, "location_mode" to "off",
                "reduced_motion" to false, "scene_id" to "summer-1", "surface_mode" to "clear",
                "follow_location" to true, "follow_weather" to true, "meter_save_mode" to false,
            )
            val legacy = prefs.all.any { (key, value) -> key in defaults && value != null && value != defaults[key] }
            prefs.edit().putBoolean("companion_feature_enabled", legacy).apply()
        }
    }

    val keystoreError: String?
        get() = when {
            unreadable(Secret.TLS_PIN) -> "本机的证书指纹无法读取，请重新填写指纹或扫描带指纹的配对码"
            unreadable(Secret.PHONE_TOKEN) -> "本机的访问密钥无法读取，请重新配对或重新填写访问密钥"
            else -> null
        }

    private fun unreadable(secret: Secret) =
        prefs.contains(secret.encrypted) && KeystoreSecretStore.read(prefs, secret) == null

    var companionFeatureEnabled: Boolean
        get() = prefs.getBoolean("companion_feature_enabled", DEFAULT_COMPANION_FEATURE_ENABLED)
        set(value) = prefs.edit().putBoolean("companion_feature_enabled", value).apply()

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
        get() = KeystoreSecretStore.read(prefs, Secret.PHONE_TOKEN).orEmpty()
        set(value) = KeystoreSecretStore.write(prefs, Secret.PHONE_TOKEN, value.trim())

    var tlsPinSha256: String
        get() = KeystoreSecretStore.read(prefs, Secret.TLS_PIN).orEmpty()
        set(value) = KeystoreSecretStore.write(prefs, Secret.TLS_PIN, value.trim())

    internal fun tlsPinForConnection(): String {
        val pin = tlsPinSha256
        if (pin.isBlank() && prefs.contains(Secret.TLS_PIN.encrypted)) {
            throw IOException("暂时无法读取证书指纹，请稍后重试")
        }
        return pin
    }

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
        get() {
            val saved = prefs.getStringSet("blacklisted_packages", null) ?: return DEFAULT_PRIVACY_BLACKLIST
            if (saved != SANDBOX_DEFAULT) return saved.toSet()
            blacklistedPackages = DEFAULT_PRIVACY_BLACKLIST
            return DEFAULT_PRIVACY_BLACKLIST
        }
        set(value) = prefs.edit().putStringSet("blacklisted_packages", value.toSet()).apply()

    internal val operations: Map<String, String>
        get() = prefs.all.filterKeys { it.startsWith("operation:") }.mapKeys { it.key.removePrefix("operation:") }.mapValues { it.value.toString() }

    internal fun operation(key: String, id: String?) {
        prefs.edit().putString("operation:$key", id).apply()
    }

    var unreadTargets: Set<String>
        get() = prefs.getStringSet("unreadTargets", emptySet()).orEmpty()
        set(value) = prefs.edit().putStringSet("unreadTargets", value).apply()

    var shareHeartRate: Boolean
        get() = prefs.getBoolean("shareHeartRate", false)
        set(value) = prefs.edit().putBoolean("shareHeartRate", value).apply()

    fun forgetPlace(tag: String) = prefs.edit().remove("place:$tag").apply()

    fun savePlace(tag: String, lat: Double, lon: Double, metres: Int) {
        prefs.edit().putString("place:$tag", "$lat,$lon,$metres").apply()
    }

    internal fun place(tag: String): dev.kinbridge.telemetry.PlaceRadius? {
        val parts = prefs.getString("place:$tag", null)?.split(',') ?: return null
        return dev.kinbridge.telemetry.PlaceRadius(parts[0].toDouble(), parts[1].toDouble(), parts[2].toInt())
    }

    var lastBackgroundSyncMs: Long
        get() = prefs.getLong("backgroundSyncMs", 0)
        set(value) = prefs.edit().putLong("backgroundSyncMs", value).apply()

    var lastTelemetrySyncMs: Long
        get() = prefs.getLong("last_telemetry_sync_ms", 0L)
        set(value) = prefs.edit().putLong("last_telemetry_sync_ms", value).apply()

    var lastTelemetryResult: String
        get() = prefs.getString("last_telemetry_result", "尚未同步").orEmpty()
        set(value) = prefs.edit().putString("last_telemetry_result", value).apply()

    var locationMode: LocationMode
        get() = LocationMode.fromWire(prefs.getString("location_mode", null))
        set(value) = prefs.edit().putString("location_mode", value.wireKey).apply()

    var lastGeoCell: String?
        get() = prefs.getString("last_geo_cell", null)
        set(value) = prefs.edit().putString("last_geo_cell", value).apply()

    var lastGeoJson: String?
        get() = prefs.getString("last_geo_json", null)
        set(value) = prefs.edit().putString("last_geo_json", value).apply()

    var lastGeoAtMs: Long
        get() = prefs.getLong("last_geo_at_ms", 0L)
        set(value) = prefs.edit().putLong("last_geo_at_ms", value).apply()

    var lastFineActiveAttemptMs: Long
        get() = prefs.getLong("last_fine_active_attempt_ms", 0L)
        set(value) = prefs.edit().putLong("last_fine_active_attempt_ms", value).apply()

    var sceneId: String
        get() = prefs.getString("scene_id", "summer-1") ?: "summer-1"
        set(value) = prefs.edit().putString("scene_id", value).apply()

    var fontPack: String?
        get() = prefs.getString("font_pack", null)
        set(value) = prefs.edit().putString("font_pack", value).apply()

    val hasChosenFontPack: Boolean get() = !fontPack.isNullOrBlank()

    var surfaceMode: String
        get() = prefs.getString("surface_mode", "clear") ?: "clear"
        set(value) = prefs.edit().putString("surface_mode", value).apply()

    var followLocation: Boolean
        get() = prefs.getBoolean("follow_location", true)
        set(value) = prefs.edit().putBoolean("follow_location", value).apply()

    var followWeather: Boolean
        get() = prefs.getBoolean("follow_weather", true)
        set(value) = prefs.edit().putBoolean("follow_weather", value).apply()

    var manualWeatherSlug: String
        get() = prefs.getString("manual_weather", "clear") ?: "clear"
        set(value) = prefs.edit().putString("manual_weather", value).apply()

    var manualHour: Float?
        get() = prefs.getFloat("manual_hour", -1f).takeIf { it >= 0 && it < 24 }
        set(value) = prefs.edit().putFloat("manual_hour", value ?: -1f).apply()

    var reducedMotion: Boolean
        get() = prefs.getBoolean("reduced_motion", false)
        set(value) = prefs.edit().putBoolean("reduced_motion", value).apply()

    var colourConfigJson: String?
        get() = prefs.getString("colour_config", null)
        set(value) = prefs.edit().putString("colour_config", value).apply()

    var customHue: Float?
        get() = if (prefs.contains("custom_hue")) prefs.getFloat("custom_hue", 0f) else null
        set(value) {
            if (value == null) prefs.edit().remove("custom_hue").apply()
            else prefs.edit().putFloat("custom_hue", value).apply()
        }

    var meterSaveMode: Boolean
        get() = prefs.getBoolean("meter_save_mode", false)
        set(value) = prefs.edit().putBoolean("meter_save_mode", value).apply()

    var lastAlertId: String?
        get() = prefs.getString("last_alert_id", null)
        set(value) = prefs.edit().putString("last_alert_id", value).apply()

    var lastHotScreenRev: Long
        get() = try {
            prefs.getLong("last_hot_screen_rev", 0L)
        } catch (_: ClassCastException) {
            prefs.getInt("last_hot_screen_rev", 0).toLong()
        }
        set(value) = prefs.edit().putLong("last_hot_screen_rev", value).apply()

    var lastHotScreenEtag: String?
        get() = prefs.getString("last_hot_screen_etag", null)
        set(value) = prefs.edit().putString("last_hot_screen_etag", value).apply()

    var launcherAlias: String
        get() = prefs.getString("launcher_alias", ".LauncherSummer") ?: ".LauncherSummer"
        set(value) = prefs.edit().putString("launcher_alias", value).apply()

    var lockscreenRedactProactive: Boolean
        get() = prefs.getBoolean("lockscreen_redact_proactive", true)
        set(value) = prefs.edit().putBoolean("lockscreen_redact_proactive", value).apply()

    var keepAliveConfirmedAtMs: Long
        get() = prefs.getLong("keep_alive_confirmed_at_ms", 0L)
        set(value) = prefs.edit().putLong("keep_alive_confirmed_at_ms", value).apply()

    fun isConfigured(): Boolean = baseUrl.startsWith("https://") && phoneToken.trim().length >= MIN_PHONE_TOKEN_LENGTH

    companion object {
        const val MIN_PHONE_TOKEN_LENGTH = 24
        const val DEFAULT_COMPANION_FEATURE_ENABLED = false

        private val SANDBOX_DEFAULT = setOf(
            "com.paypal.android.p2pmobile",
            "com.revolut.revolut",
            "com.chase.sig.android",
            "com.bankofamerica.cashpromobile",
            "com.barclays.android.barclaysmobilebanking",
            "com.monzo.android",
            "com.x8bit.bitwarden",
            "com.onepassword.android",
            "keepass2android.keepass2android",
        )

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
