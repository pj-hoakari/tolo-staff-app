package dev.usbharu.tolo_staff

import java.net.HttpURLConnection
import java.net.URI
import org.junit.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class LocalDevelopmentConnectionBuilderTest {
    @Test
    fun httpsTargetsAreAllowed() {
        val builder = LocalDevelopmentConnectionBuilder(URI("http://localhost:18080"))
        val connection = builder.openConnection(URI("https://issuer.example.com/oauth2/token"))
        try {
            assertIs<HttpURLConnection>(connection)
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun loopbackHttpTargetsAreAllowed() {
        val builder = LocalDevelopmentConnectionBuilder(URI("http://localhost:18080"))
        listOf("localhost", "tenant.localhost", "127.0.0.1", "10.0.2.2", "[::1]").forEach { host ->
            val connection = builder.openConnection(URI("http://$host:18080/oauth2/token"))
            try {
                assertIs<HttpURLConnection>(connection)
            } finally {
                connection.disconnect()
            }
        }
    }

    @Test
    fun nonLoopbackHttpTargetsAreRejected() {
        val builder = LocalDevelopmentConnectionBuilder(URI("http://localhost:18080"))
        assertFailsWith<IllegalArgumentException> {
            builder.openConnection(URI("http://example.com/oauth2/token"))
        }
    }

    @Test
    fun nonLoopbackHttpIssuerIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            LocalDevelopmentConnectionBuilder(URI("http://example.com:18080"))
        }
    }
}
