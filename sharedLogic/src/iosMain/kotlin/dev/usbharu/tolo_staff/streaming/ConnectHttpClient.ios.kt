package dev.usbharu.tolo_staff.streaming

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout

internal actual fun createConnectHttpClient(timeoutMillis: Long): HttpClient = HttpClient(Darwin) {
    install(HttpTimeout) {
        requestTimeoutMillis = timeoutMillis
        connectTimeoutMillis = timeoutMillis
        socketTimeoutMillis = timeoutMillis
    }
    // URLSession negotiates HTTP/1.1 or HTTP/2 through ALPN. Connect works on
    // both, so the Darwin engine is left at its default protocol handling.
}
