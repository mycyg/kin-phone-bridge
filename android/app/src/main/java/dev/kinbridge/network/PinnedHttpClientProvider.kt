package dev.kinbridge.network

import dev.kinbridge.data.AppPrefs
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class PinnedHttpClientProvider internal constructor(private val newBuilder: () -> OkHttpClient.Builder) {
    constructor() : this({ OkHttpClient.Builder() })

    private var config: Pair<String, String>? = null
    private var baseClient: OkHttpClient? = null

    fun clientFor(prefs: AppPrefs, readTimeoutSec: Long = 10L, writeTimeoutSec: Long = 10L): OkHttpClient =
        clientFor(prefs.baseUrl, prefs.tlsPinForConnection(), readTimeoutSec, writeTimeoutSec)

    @Synchronized
    fun clientFor(url: String, pin: String, readTimeoutSec: Long = 10L, writeTimeoutSec: Long = 10L): OkHttpClient {
        val key = url to pin
        if (key != config) {
            val builder = newBuilder()
            if (key.second.isNotBlank()) {
                val tls = PinnedTlsFactory.create(key.second)
                builder.sslSocketFactory(tls.socketFactory, tls.trustManager)
                    .hostnameVerifier(tls.hostnameVerifier)
            }
            onNetworkChanged()
            baseClient = builder.build()
            config = key
        }
        return checkNotNull(baseClient).newBuilder()
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSec, TimeUnit.SECONDS)
            .build()
    }

    @Synchronized
    fun onNetworkChanged() {
        baseClient?.dispatcher?.cancelAll()
        baseClient?.connectionPool?.evictAll()
    }

    companion object {
        val shared = PinnedHttpClientProvider()
    }
}
