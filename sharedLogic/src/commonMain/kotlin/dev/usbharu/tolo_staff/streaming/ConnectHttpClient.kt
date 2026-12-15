package dev.usbharu.tolo_staff.streaming

import io.ktor.client.HttpClient

/**
 * Creates the engine-specific HTTP client used by [ConnectRpcClient].
 *
 * The Connect protocol works over HTTP/1.1 and HTTP/2. Android and JVM pin
 * OkHttp to HTTP/1.1; iOS uses URLSession, which negotiates the protocol with
 * the gateway.
 */
internal expect fun createConnectHttpClient(timeoutMillis: Long): HttpClient
