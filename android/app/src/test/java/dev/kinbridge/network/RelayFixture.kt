package dev.kinbridge.network

import android.content.SharedPreferences
import dev.kinbridge.data.AppPrefs
import java.lang.reflect.Proxy
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal fun inMemoryPreferences(): SharedPreferences {
    val values = mutableMapOf<String, Any>()
    val pending = mutableMapOf<String, Any?>()
    val interfaces = arrayOf(SharedPreferences::class.java, SharedPreferences.Editor::class.java)
    return Proxy.newProxyInstance(AppPrefs::class.java.classLoader, interfaces) { proxy, method, args ->
        when (method.name) {
            "getAll" -> values.toMap()
            "contains" -> args[0] in values
            "getBoolean", "getStringSet", "getString" -> values[args[0] as String] ?: args[1]
            "edit" -> proxy
            "putBoolean", "putStringSet", "putString" -> {
                pending[args[0] as String] = args[1]
                proxy
            }
            "apply" -> {
                for ((key, value) in pending) if (value == null) values.remove(key) else values[key] = value
                pending.clear()
                null
            }
            else -> error("Unexpected preferences call: ${method.name}")
        }
    } as SharedPreferences
}

// Exercise the real client through request serialization. Only the HTTP peer is simulated.
internal fun relayFixture(
    storage: SharedPreferences = inMemoryPreferences(),
    reply: (Request) -> Pair<Int, String>,
): KinRelayClient {
    val prefs = AppPrefs(storage)
    prefs.baseUrl = "https://bridge.test"
    storage.edit().putString("phone_token", "t".repeat(32)).apply()
    return KinRelayClient(prefs, httpFixture(reply))
}

internal fun httpFixture(reply: (Request) -> Pair<Int, String>) =
    PinnedHttpClientProvider {
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val (status, body) = reply(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("fixture").body(body.toResponseBody()).build()
        }
    }
