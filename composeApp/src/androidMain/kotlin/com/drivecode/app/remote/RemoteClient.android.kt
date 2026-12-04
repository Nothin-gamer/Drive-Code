package com.drivecode.app.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import java.util.concurrent.TimeUnit

internal actual fun createRemoteHttpClient(): HttpClient = HttpClient(OkHttp) {
    expectSuccess = false
    install(WebSockets)
    install(HttpTimeout) {
        connectTimeoutMillis = 15_000
    }
    engine {
        config {
            connectTimeout(15, TimeUnit.SECONDS)
            readTimeout(0, TimeUnit.MILLISECONDS)
            writeTimeout(0, TimeUnit.MILLISECONDS)
            retryOnConnectionFailure(true)
            pingInterval(20, TimeUnit.SECONDS)
        }
    }
}
