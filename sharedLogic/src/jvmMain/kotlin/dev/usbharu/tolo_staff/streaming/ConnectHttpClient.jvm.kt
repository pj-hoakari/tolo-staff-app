package dev.usbharu.tolo_staff.streaming

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import okhttp3.Protocol

internal actual fun createConnectHttpClient(timeoutMillis: Long): HttpClient = HttpClient(OkHttp) {
    install(HttpTimeout) {
        requestTimeoutMillis = timeoutMillis
        connectTimeoutMillis = timeoutMillis
        socketTimeoutMillis = timeoutMillis
    }
    engine {
        config {
            protocols(listOf(Protocol.HTTP_1_1))
        }
    }
}
